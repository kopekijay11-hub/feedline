package ca.feedline;

import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.dto.ItemsPage;
import ca.feedline.repository.FeedSourceRepository;
import ca.feedline.repository.ItemRepository;
import ca.feedline.service.ItemQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(properties = {
        "feed.scheduling-enabled=false",
        "feed.poll-delay=86400000"
})
class ItemSearchIntegrationTest {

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
    }

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private FeedSourceRepository feedSources;

    @Autowired
    private ItemRepository items;

    @Autowired
    private ItemQueryService queryService;

    @BeforeEach
    void clean() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            items.deleteAll();
            feedSources.deleteAll();
        });
    }

    private void seed(FeedSource source, String guid, String title, String summary) {
        Instant now = Instant.parse("2026-12-05T12:00:00Z");
        items.save(new Item(source, guid, "https://example.com/" + guid, title, summary, now, now));
    }

    private ItemsPage search(String q) {
        return queryService.list(null, (List<Long>) null, q, null, null, null, null, null, 20, null);
    }

    @Test
    void searchSportsFindsHockeyStory() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            FeedSource wire = feedSources.save(new FeedSource("Wire", "https://wire.example/rss"));
            seed(wire, "h1", "Senators edge Leafs in overtime thriller", "The hockey club won again at home.");
            seed(wire, "b1", "Bank holds rates steady", "The central bank kept its policy rate unchanged.");
        });

        ItemsPage page = search("sports");

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items().get(0).title()).contains("Senators");
    }

    @Test
    void searchWeatherFindsStormStory() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            FeedSource wire = feedSources.save(new FeedSource("Wire", "https://wire.example/rss"));
            seed(wire, "w1", "Storm knocks out power across the valley", "Crews worked through the night.");
            seed(wire, "b1", "Bank holds rates steady", "The central bank kept its policy rate unchanged.");
        });

        ItemsPage page = search("weather");

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items().get(0).title()).contains("Storm");
    }

    @Test
    void searchMatchesSourceName() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            FeedSource wire = feedSources.save(new FeedSource("Ottawa Sports Wire", "https://osw.example/rss"));
            seed(wire, "a1", "Council approves new arena funding", "The vote passed late on Tuesday.");
        });

        ItemsPage page = search("Ottawa Sports");

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items().get(0).title()).contains("arena");
    }
}
