package ca.feedline;

import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.domain.StoryCluster;
import ca.feedline.domain.StoryClusterMember;
import ca.feedline.dto.ItemsPage;
import ca.feedline.repository.FeedSourceRepository;
import ca.feedline.repository.ItemRepository;
import ca.feedline.repository.StoryClusterMemberRepository;
import ca.feedline.repository.StoryClusterRepository;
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

    @Autowired
    private StoryClusterRepository clusters;

    @Autowired
    private StoryClusterMemberRepository members;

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

    private ItemsPage search(String q, String sort) {
        return queryService.list(null, (List<Long>) null, q, null, null, null, null, null, 20, sort);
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

    private StoryClusterMember member(Item item, long clusterId) {
        StoryClusterMember m = new StoryClusterMember();
        m.setItemId(item.getId());
        m.setClusterId(clusterId);
        m.setMatchedRule("R1");
        m.setSimilarity(0.9);
        m.setJoinedAt(Instant.parse("2026-12-05T12:00:00Z"));
        return members.save(m);
    }

    @Test
    void searchSportsRankedByClusterSizeThenRecency() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            FeedSource wire = feedSources.save(new FeedSource("Wire", "https://wire.example/rss"));
            Instant base = Instant.parse("2026-12-05T12:00:00Z");
            Item c1 = items.save(new Item(wire, "c1", "https://example.com/c1", "sports update one", "hockey", base.plusSeconds(3), base.plusSeconds(3)));
            Item c2 = items.save(new Item(wire, "c2", "https://example.com/c2", "sports update two", "hockey", base.plusSeconds(2), base.plusSeconds(2)));
            Item c3 = items.save(new Item(wire, "c3", "https://example.com/c3", "sports update three", "hockey", base.plusSeconds(1), base.plusSeconds(1)));
            Item m1 = items.save(new Item(wire, "m1", "https://example.com/m1", "sports update four", "hockey", base, base));
            Item u1 = items.save(new Item(wire, "u1", "https://example.com/u1", "sports update five", "hockey", base.minusSeconds(1), base.minusSeconds(1)));

            StoryCluster clA = new StoryCluster();
            clA.setRepresentativeItemId(c1.getId());
            clA.setCreatedAt(base);
            clA.setFirstSeenAt(base);
            clA.setLastSeenAt(base);
            clusters.saveAndFlush(clA);

            StoryCluster clB = new StoryCluster();
            clB.setRepresentativeItemId(m1.getId());
            clB.setCreatedAt(base);
            clB.setFirstSeenAt(base);
            clB.setLastSeenAt(base);
            clusters.saveAndFlush(clB);

            member(c1, clA.getId());
            member(c2, clA.getId());
            member(c3, clA.getId());
            member(m1, clB.getId());
        });

        ItemsPage page = search("sports", "top");

        assertThat(page.total()).isEqualTo(5);
        assertThat(page.items().get(0).title()).contains("sports update one");
        assertThat(page.items().get(3).title()).contains("sports update four");
        assertThat(page.items().get(4).title()).contains("sports update five");
    }

    @Test
    void searchBusinessAndFinancesExpand() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            FeedSource wire = feedSources.save(new FeedSource("Wire", "https://wire.example/rss"));
            seed(wire, "u1", "Jobless claims rise as unemployment edges up", "The labor market cooled last month.");
            seed(wire, "b1", "Banking sector sees strong lending growth", "Lenders posted strong quarterly results.");
        });

        ItemsPage businessPage = search("business");
        assertThat(businessPage.total()).isEqualTo(1);
        assertThat(businessPage.items().get(0).title()).contains("unemployment");

        ItemsPage financesPage = search("finances");
        assertThat(financesPage.total()).isEqualTo(1);
        assertThat(financesPage.items().get(0).title()).contains("Banking");
    }
}
