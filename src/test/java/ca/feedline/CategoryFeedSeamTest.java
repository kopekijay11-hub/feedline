package ca.feedline;

import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.repository.FeedSourceRepository;
import ca.feedline.repository.ItemRepository;
import com.rometools.rome.feed.synd.SyndEntry;
import com.rometools.rome.feed.synd.SyndFeed;
import com.rometools.rome.io.SyndFeedInput;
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

import java.io.StringReader;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class CategoryFeedSeamTest {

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
        registry.add("feed.scheduling-enabled", () -> "false");
        registry.add("feed.outbox.enabled", () -> "false");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FeedSourceRepository sources;

    @Autowired
    private ItemRepository items;

    @BeforeEach
    void setUp() {
        items.deleteAll();
        sources.deleteAll();
        FeedSource world = sources.save(new FeedSource("BBC News World", "https://example.test/world"));
        FeedSource tech = sources.save(new FeedSource("The Verge", "https://example.test/tech"));
        Instant base = Instant.parse("2026-11-25T12:00:00Z");
        for (int i = 0; i < 55; i++) {
            items.save(new Item(world, "world-" + i, "https://example.test/world/" + i,
                    "World item " + i, "summary " + i, base.plusSeconds(i), base.plusSeconds(i)));
        }
        items.save(new Item(tech, "tech-null", "https://example.test/tech/null",
                "Tech null published", "tech summary", null, base.plusSeconds(100)));
        items.save(new Item(tech, "tech-hostile", "https://example.test/tech/hostile",
                "<script>alert(\"x\")</script> & hostile", "<![CDATA[summary <b>bold</b> & more]]>",
                base.plusSeconds(101), base.plusSeconds(101)));
    }

    @Test
    void categoryFeedContainsOnlyCategorySourcesAndCapsAtFifty() throws Exception {
        MvcResult result = mockMvc.perform(get("/feed/world.xml"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=60"))
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getContentType()).contains("application/rss+xml");
        assertThat(body).contains("<title>Feedline \u2014 World</title>");
        assertThat(body).contains("World item 54");
        assertThat(body).doesNotContain("Tech null published");

        SyndFeed feed = new SyndFeedInput().build(new StringReader(body));
        assertThat(feed.getEntries()).hasSize(50);
        assertThat(feed.getEntries().get(0).getTitle()).isEqualTo("World item 54");
    }

    @Test
    void allFeedSpansCategoriesAndUsesFetchedAtFallback() throws Exception {
        String body = mockMvc.perform(get("/feed/all.xml"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        SyndFeed feed = new SyndFeedInput().build(new StringReader(body));
        assertThat(feed.getEntries()).hasSize(50);
        assertThat(feed.getEntries().stream().map(SyndEntry::getTitle).toList())
                .contains("Tech null published");
    }

    @Test
    void unknownCategoryIsNotFound() throws Exception {
        mockMvc.perform(get("/feed/not-a-category.xml")).andExpect(status().isNotFound());
    }

    @Test
    void businessMarketsRedirectsToTrading() throws Exception {
        mockMvc.perform(get("/feed/business-markets.xml"))
                .andExpect(status().isMovedPermanently())
                .andExpect(header().string("Location", "/feed/trading.xml"));
    }

    @Test
    void conditionalGetReturnsNotModified() throws Exception {
        MvcResult first = mockMvc.perform(get("/feed/world.xml"))
                .andExpect(status().isOk())
                .andReturn();
        String etag = first.getResponse().getHeader("ETag");
        assertThat(etag).isNotBlank();
        mockMvc.perform(get("/feed/world.xml").header("If-None-Match", etag))
                .andExpect(status().isNotModified())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
    }

    @Test
    void hostileTextRoundTripsAsInertText() throws Exception {
        String body = mockMvc.perform(get("/feed/technology.xml"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        SyndFeed feed = new SyndFeedInput().build(new StringReader(body));
        SyndEntry hostile = feed.getEntries().stream()
                .filter(e -> e.getTitle().contains("hostile"))
                .findFirst()
                .orElseThrow();
        assertThat(hostile.getTitle()).isEqualTo("<script>alert(\"x\")</script> & hostile");
        assertThat(hostile.getDescription().getValue()).isEqualTo("<![CDATA[summary <b>bold</b> & more]]>");
    }

    @Test
    void opmlListsEveryCategoryAndAllFeed() throws Exception {
        String body = mockMvc.perform(get("/feed/index.opml"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> expected = List.of(
                "/feed/world.xml", "/feed/trading.xml", "/feed/canada.xml",
                "/feed/united-states.xml", "/feed/europe.xml", "/feed/asia-pacific.xml",
                "/feed/technology.xml", "/feed/official-releases.xml", "/feed/company-news.xml",
                "/feed/all.xml");
        for (String path : expected) {
            assertThat(body).contains(path);
        }
    }

    @Test
    void jobsCategoryFeedRendersAdmittedJobSources() throws Exception {
        FeedSource jobs = sources.save(new FeedSource("We Work Remotely",
                "https://weworkremotely.com/remote-jobs.rss"));
        FeedSource ottawa = sources.save(new FeedSource("Canada Job Bank Ottawa",
                "https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?mid=22409"));
        FeedSource software = sources.save(new FeedSource("Canada Job Bank Software",
                "https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?searchstring=software"));
        Instant base = Instant.parse("2026-12-28T12:00:00Z");
        items.save(new Item(jobs, "jobs-1", "https://weworkremotely.com/remote-jobs.rss/1",
                "Remote jobs item 1", "summary 1", base, base));
        items.save(new Item(ottawa, "ottawa-1", "https://www.jobbank.gc.ca/jobposting/ottawa-1",
                "Ottawa jobs item 1", "Location: Ottawa (ON)", base.plusSeconds(10), base.plusSeconds(10)));
        items.save(new Item(software, "software-1", "https://www.jobbank.gc.ca/jobposting/software-1",
                "Software jobs item 1", "Software developer", base.plusSeconds(20), base.plusSeconds(20)));

        MvcResult result = mockMvc.perform(get("/feed/jobs.xml"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=60"))
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getContentType()).contains("application/rss+xml");
        assertThat(body).contains("<title>Feedline \u2014 Jobs</title>");
        assertThat(body).contains("Remote jobs item 1");
        assertThat(body).contains("Ottawa jobs item 1");
        assertThat(body).contains("Software jobs item 1");

        SyndFeed feed = new SyndFeedInput().build(new StringReader(body));
        assertThat(feed.getEntries()).hasSize(3);

        String opml = mockMvc.perform(get("/feed/index.opml"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(opml).contains("/feed/jobs.xml");
    }

    @Test
    void sportsCategoryFeedRendersAdmittedSportSources() throws Exception {
        FeedSource nhl = sources.save(new FeedSource("ESPN NHL", "https://www.espn.com/espn/rss/nhl/news"));
        FeedSource soccer = sources.save(new FeedSource("BBC Sport", "https://feeds.bbci.co.uk/sport/rss.xml"));
        Instant base = Instant.parse("2026-12-28T12:00:00Z");
        items.save(new Item(nhl, "nhl-1", "https://www.espn.com/nhl/story/1", "NHL headline 1", "summary 1", base, base));
        items.save(new Item(soccer, "soccer-1", "https://www.bbc.co.uk/sport/1", "Soccer headline 1", "summary 1", base.plusSeconds(10), base.plusSeconds(10)));

        MvcResult result = mockMvc.perform(get("/feed/sports.xml"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=60"))
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getContentType()).contains("application/rss+xml");
        assertThat(body).contains("<title>Feedline \u2014 Sports</title>");
        assertThat(body).contains("NHL headline 1");
        assertThat(body).contains("Soccer headline 1");

        SyndFeed feed = new SyndFeedInput().build(new StringReader(body));
        assertThat(feed.getEntries()).hasSize(2);

        String opml = mockMvc.perform(get("/feed/index.opml"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(opml).contains("/feed/sports.xml");
    }

    @Test
    void ottawaCategoryFeedRendersAdmittedOttawaSources() throws Exception {
        FeedSource ctv = sources.save(new FeedSource("CTV Ottawa",
                "https://www.ctvnews.ca/arc/outboundfeeds/rss/category/ottawa/?outputType=xml"));
        FeedSource oct = sources.save(new FeedSource("OC Transpo",
                "https://www.octranspo.com/en/feeds/updates-en/"));
        Instant base = Instant.parse("2026-12-29T12:00:00Z");
        items.save(new Item(ctv, "ctv-ott-1", "https://www.ctvnews.ca/ottawa/article/1",
                "Ottawa local headline 1", "summary 1", base, base));
        items.save(new Item(oct, "oct-1", "https://www.octranspo.com/en/alerts/1",
                "OC Transpo alert 1", "summary 2", base.plusSeconds(10), base.plusSeconds(10)));

        MvcResult result = mockMvc.perform(get("/feed/ottawa.xml"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=60"))
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getContentType()).contains("application/rss+xml");
        assertThat(body).contains("<title>Feedline \u2014 Ottawa</title>");
        assertThat(body).contains("Ottawa local headline 1");
        assertThat(body).contains("OC Transpo alert 1");

        SyndFeed feed = new SyndFeedInput().build(new StringReader(body));
        assertThat(feed.getEntries()).hasSize(2);

        String opml = mockMvc.perform(get("/feed/index.opml"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(opml).contains("/feed/ottawa.xml");
    }
}
