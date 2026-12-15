package ca.feedline;

import ca.feedline.config.SourceRegistryInitializer;
import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.health.SourceLag;
import ca.feedline.health.SourceLagService;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class SourceLagSeamTest {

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
        registry.add("feed.poll-delay", () -> "60000");
        registry.add("feed.scheduling-enabled", () -> "false");
        registry.add("feed.sources[0].name", () -> "Configured Source");
        registry.add("feed.sources[0].url", () -> "http://example.test/configured");
        registry.add("feed.sources[0].enabled", () -> "true");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FeedSourceRepository sources;

    @Autowired
    private ItemRepository items;

    @Autowired
    private SourceLagService lagService;

    @Autowired
    private SourceRegistryInitializer initializer;

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        items.deleteAll();
        sources.deleteAll();
        initializer.run(null);
    }

    @AfterEach
    void tearDown() {
        items.deleteAll();
        sources.deleteAll();
    }

    @Test
    void percentilesAreCorrectOnSeededItems() {
        FeedSource source = source("Pct Source");
        Instant base = Instant.now();
        for (int lag : new int[] {50, 10, 40, 20, 30}) {
            item(source, "g-" + lag, base.minusSeconds(lag), base);
        }

        SourceLag row = byName(lagService.lags(7), "Pct Source");

        assertThat(row.itemCount()).isEqualTo(5);
        assertThat(row.medianLagSeconds()).isEqualTo(30);
        assertThat(row.p90LagSeconds()).isEqualTo(46);
        assertThat(row.maxLagSeconds()).isEqualTo(50);
        assertThat(row.nullPublishedCount()).isZero();
        assertThat(row.negativeLagCount()).isZero();
    }

    @Test
    void nullAndNegativePublishedAtAreCountedAndExcluded() {
        FeedSource source = source("Mixed Source");
        Instant base = Instant.now();
        item(source, "g-100", base.minusSeconds(100), base);
        item(source, "g-300", base.minusSeconds(300), base);
        item(source, "g-null", null, base);
        item(source, "g-negative", base.plusSeconds(200), base);

        SourceLag row = byName(lagService.lags(7), "Mixed Source");

        assertThat(row.itemCount()).isEqualTo(4);
        assertThat(row.nullPublishedCount()).isEqualTo(1);
        assertThat(row.negativeLagCount()).isEqualTo(1);
        assertThat(row.medianLagSeconds()).isEqualTo(200);
        assertThat(row.p90LagSeconds()).isEqualTo(280);
        assertThat(row.maxLagSeconds()).isEqualTo(300);
    }

    @Test
    void windowIsClampedToOneToThirtyDays() {
        FeedSource source = source("Window Source");
        Instant now = Instant.now();
        item(source, "g-2h", now.minusSeconds(7200).minusSeconds(100), now.minusSeconds(7200));
        item(source, "g-10d", now.minusSeconds(10 * 86400L).minusSeconds(100), now.minusSeconds(10 * 86400L));
        item(source, "g-40d", now.minusSeconds(40 * 86400L).minusSeconds(100), now.minusSeconds(40 * 86400L));

        SourceLag oneDay = byName(lagService.lags(0), "Window Source");
        assertThat(oneDay.itemCount()).isEqualTo(1);

        SourceLag sevenDays = byName(lagService.lags(7), "Window Source");
        assertThat(sevenDays.itemCount()).isEqualTo(1);

        SourceLag thirtyDays = byName(lagService.lags(100), "Window Source");
        assertThat(thirtyDays.itemCount()).isEqualTo(2);
    }

    @Test
    void endpointReturnsShapeSortedByMedianAndRefusesInvalidDays() throws Exception {
        Instant now = Instant.now();
        FeedSource fast = source("Fast Source");
        FeedSource slow = source("Slow Source");
        FeedSource nullOnly = source("Null Only");
        item(fast, "g-fast", now.minusSeconds(100), now);
        item(slow, "g-slow", now.minusSeconds(5000), now);
        item(nullOnly, "g-null", null, now);

        MvcResult res = mockMvc.perform(get("/api/v1/sources/lag"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = mapper.readTree(res.getResponse().getContentAsString());
        assertThat(root.isArray()).isTrue();
        assertThat(root.size()).isEqualTo(3);

        assertThat(root.get(0).get("sourceName").asText()).isEqualTo("Slow Source");
        assertThat(root.get(1).get("sourceName").asText()).isEqualTo("Fast Source");
        assertThat(root.get(2).get("sourceName").asText()).isEqualTo("Null Only");

        JsonNode slowNode = root.get(0);
        assertThat(slowNode.get("itemCount").asLong()).isEqualTo(1);
        assertThat(slowNode.get("medianLagSeconds").asLong()).isEqualTo(5000);
        assertThat(slowNode.get("p90LagSeconds").asLong()).isEqualTo(5000);
        assertThat(slowNode.get("maxLagSeconds").asLong()).isEqualTo(5000);
        assertThat(slowNode.get("nullPublishedCount").asLong()).isZero();
        assertThat(slowNode.get("negativeLagCount").asLong()).isZero();

        JsonNode nullNode = root.get(2);
        assertThat(nullNode.get("itemCount").asLong()).isEqualTo(1);
        assertThat(nullNode.get("nullPublishedCount").asLong()).isEqualTo(1);
        assertThat(nullNode.get("medianLagSeconds").isNull()).isTrue();

        for (String invalid : new String[] {"0", "31", "abc"}) {
            mockMvc.perform(get("/api/v1/sources/lag?days=" + invalid))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
        }
        mockMvc.perform(get("/api/v1/sources/lag?bogus=1"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
        mockMvc.perform(get("/api/v1/sources/lag?days=1")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/sources/lag?days=30")).andExpect(status().isOk());
    }

    private FeedSource source(String name) {
        return sources.save(new FeedSource(name, "http://example.test/" + name.replace(' ', '-')));
    }

    private void item(FeedSource source, String guid, Instant publishedAt, Instant fetchedAt) {
        items.save(new Item(source, guid, "http://example.test/" + guid, "title " + guid, "summary",
                publishedAt, fetchedAt));
    }

    private static SourceLag byName(List<SourceLag> lags, String name) {
        return lags.stream().filter(l -> name.equals(l.sourceName())).findFirst().orElseThrow();
    }
}
