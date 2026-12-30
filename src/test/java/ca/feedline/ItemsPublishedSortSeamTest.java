package ca.feedline;

import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.repository.FeedSourceRepository;
import ca.feedline.repository.ItemRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Hermetic seam tests for {@code /api/v1/items?sort=published}:
 * - same {@code fetched_at}, different {@code published_at} -> picks max {@code published_at}
 * - {@code null} {@code published_at} sorts {@code NULLS LAST} behind dated items
 * - all-null {@code published_at} falls back to {@code fetched_at DESC, id DESC}
 * - keyset cursor pagination across pages and 400 on mismatched cursor mode
 */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class ItemsPublishedSortSeamTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16.16-alpine")
            .withDatabaseName("feedline")
            .withUsername("feedline")
            .withPassword("feedline");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("feed.poll-delay", () -> "86400000");
        registry.add("feed.scheduling-enabled", () -> "false");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FeedSourceRepository sources;

    @Autowired
    private ItemRepository items;

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    @AfterEach
    void clean() {
        items.deleteAll();
        sources.deleteAll();
    }

    private FeedSource saveSource(String name, String url) {
        FeedSource s = new FeedSource();
        s.setName(name);
        s.setUrl(url);
        s.setEnabled(true);
        return sources.save(s);
    }

    private Item saveItem(FeedSource source, String guid, String title, Instant publishedAt, Instant fetchedAt) {
        Item it = new Item();
        it.setSource(source);
        it.setGuid(guid);
        it.setLink("https://example.test/" + guid);
        it.setTitle(title);
        it.setPublishedAt(publishedAt);
        it.setFetchedAt(fetchedAt);
        return items.save(it);
    }

    private JsonNode getJson(String path) throws Exception {
        MvcResult res = mockMvc.perform(get(path)).andExpect(status().isOk()).andReturn();
        return mapper.readTree(res.getResponse().getContentAsString());
    }

    @Test
    void sortPublished_sameFetchedAt_picksMaxPublishedAndNullsLast() throws Exception {
        FeedSource boc = saveSource("Bank of Canada Press Releases", "https://example.test/boc.xml");
        Instant sameFetched = Instant.parse("2026-12-21T12:00:00Z");

        // Insert newest-published first, mid second, null third, oldest-published LAST (highest id)
        // to reproduce the exact failure mode where sort=recent (fetched_at DESC, id DESC) picks 2026-07-27.
        Item newest = saveItem(boc, "boc-dec09", "Policy Rate Decision Dec 9",
                Instant.parse("2026-12-09T14:45:00Z"), sameFetched);
        Item mid = saveItem(boc, "boc-oct01", "October Speech",
                Instant.parse("2026-10-01T14:00:00Z"), sameFetched);
        Item undated = saveItem(boc, "boc-null", "Undated Notice",
                null, sameFetched);
        Item oldest = saveItem(boc, "boc-jul27", "July Release",
                Instant.parse("2026-07-27T14:00:00Z"), sameFetched);

        // sort=recent preserves existing fetched_at DESC, id DESC behaviour (picks highest id = oldest)
        JsonNode recentTop = getJson("/api/v1/items?sources=" + boc.getId() + "&size=1&sort=recent");
        assertThat(recentTop.get("items")).hasSize(1);
        assertThat(recentTop.get("items").get(0).get("id").asLong()).isEqualTo(oldest.getId());

        // sort=published picks max published_at (2026-12-09), NOT oldest and NOT null
        JsonNode pubTop = getJson("/api/v1/items?sources=" + boc.getId() + "&size=1&sort=published");
        assertThat(pubTop.get("items")).hasSize(1);
        assertThat(pubTop.get("items").get(0).get("id").asLong()).isEqualTo(newest.getId());
        assertThat(pubTop.get("items").get(0).get("title").asText()).isEqualTo("Policy Rate Decision Dec 9");

        // Full order: newest -> mid -> oldest -> undated (NULLS LAST)
        JsonNode full = getJson("/api/v1/items?sources=" + boc.getId() + "&size=10&sort=published");
        List<Long> actualIds = new ArrayList<>();
        for (JsonNode n : full.get("items")) {
            actualIds.add(n.get("id").asLong());
        }
        assertThat(actualIds).containsExactly(newest.getId(), mid.getId(), oldest.getId(), undated.getId());
    }

    @Test
    void sortPublished_cursorPagination_walksAllPagesWithoutSkipOrDuplicate() throws Exception {
        FeedSource fed = saveSource("Federal Reserve Press Releases", "https://example.test/fed.xml");
        Instant t1 = Instant.parse("2026-12-10T10:00:00Z");
        Instant t2 = Instant.parse("2026-12-20T10:00:00Z");

        Item a = saveItem(fed, "fed-1", "Oldest dated", Instant.parse("2026-11-01T10:00:00Z"), t2);
        Item b = saveItem(fed, "fed-2", "Newest dated", Instant.parse("2026-12-18T10:00:00Z"), t1);
        Item c = saveItem(fed, "fed-3", "Null pub newer fetch", null, t2);
        Item d = saveItem(fed, "fed-4", "Null pub older fetch", null, t1);

        List<Long> collected = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            String url = "/api/v1/items?sources=" + fed.getId() + "&size=2&sort=published"
                    + (cursor == null ? "" : "&cursor=" + cursor);
            JsonNode page = getJson(url);
            for (JsonNode n : page.get("items")) {
                collected.add(n.get("id").asLong());
            }
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").asText();
            pages++;
        } while (cursor != null && pages < 10);

        assertThat(pages).isEqualTo(2);
        assertThat(collected).containsExactly(b.getId(), a.getId(), c.getId(), d.getId());

        // Published cursor rejected on sort=recent and sort=top
        JsonNode firstPage = getJson("/api/v1/items?sources=" + fed.getId() + "&size=1&sort=published");
        String pubCursor = firstPage.get("nextCursor").asText();
        mockMvc.perform(get("/api/v1/items?sort=recent&cursor=" + pubCursor))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/items?sort=top&cursor=" + pubCursor))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sortPublished_allNullPublishedAt_fallsBackToFetchedAtDesc() throws Exception {
        FeedSource boj = saveSource("Bank of Japan News", "https://example.test/boj.xml");
        Item older = saveItem(boj, "boj-1", "Earlier fetch", null, Instant.parse("2026-12-19T08:00:00Z"));
        Item newer = saveItem(boj, "boj-2", "Later fetch", null, Instant.parse("2026-12-21T08:00:00Z"));

        JsonNode page = getJson("/api/v1/items?sources=" + boj.getId() + "&size=1&sort=published");
        assertThat(page.get("items")).hasSize(1);
        assertThat(page.get("items").get(0).get("id").asLong()).isEqualTo(newer.getId());
        assertThat(older.getId()).isNotEqualTo(newer.getId());
    }
}
