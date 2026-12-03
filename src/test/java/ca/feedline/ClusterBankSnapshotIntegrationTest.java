package ca.feedline;

import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.domain.StoryCluster;
import ca.feedline.domain.StoryClusterMember;
import ca.feedline.repository.ClusterBankVersionRepository;
import ca.feedline.repository.FeedSourceRepository;
import ca.feedline.repository.ItemRepository;
import ca.feedline.repository.StoryClusterMemberRepository;
import ca.feedline.repository.StoryClusterRepository;
import ca.feedline.service.ClusterBankService;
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

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(properties = {
        "feed.scheduling-enabled=false",
        "feed.poll-delay=86400000"
})
class ClusterBankSnapshotIntegrationTest {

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
    private StoryClusterRepository clusters;

    @Autowired
    private StoryClusterMemberRepository members;

    @Autowired
    private ClusterBankVersionRepository bankVersions;

    @Autowired
    private ClusterBankService clusterBankService;

    @BeforeEach
    void clean() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            bankVersions.deleteAll();
            members.deleteAll();
            clusters.deleteAll();
            items.deleteAll();
            feedSources.deleteAll();
        });
    }

    @Test
    void scheduledSnapshotBanksClusterWithLazySourceNames() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            Instant now = Instant.parse("2026-12-03T12:00:00Z");
            FeedSource s1 = feedSources.save(new FeedSource("Alpha Wire", "https://alpha.example/rss"));
            FeedSource s2 = feedSources.save(new FeedSource("Beta Wire", "https://beta.example/rss"));

            Item i1 = new Item();
            i1.setTitle("Markets rally on surprise data");
            i1.setLink("https://alpha.example/a1");
            i1.setGuid("alpha-a1");
            i1.setSource(s1);
            i1.setPublishedAt(now.minusSeconds(7200));
            i1.setFetchedAt(now.minusSeconds(3600));
            i1 = items.save(i1);

            Item i2 = new Item();
            i2.setTitle("Markets rally after surprise data");
            i2.setLink("https://beta.example/b1");
            i2.setGuid("beta-b1");
            i2.setSource(s2);
            i2.setPublishedAt(now.minusSeconds(7000));
            i2.setFetchedAt(now.minusSeconds(3500));
            i2 = items.save(i2);

            StoryCluster cluster = new StoryCluster();
            cluster.setRepresentativeItemId(i1.getId());
            cluster.setCreatedAt(now.minusSeconds(1800));
            cluster.setFirstSeenAt(now.minusSeconds(7200));
            cluster.setLastSeenAt(now.minusSeconds(3500));
            cluster = clusters.save(cluster);

            StoryClusterMember m1 = new StoryClusterMember();
            m1.setClusterId(cluster.getId());
            m1.setItemId(i1.getId());
            m1.setJoinedAt(now.minusSeconds(1800));
            m1.setMatchedRule("REPRESENTATIVE");
            m1.setSimilarity(1.0);
            members.save(m1);

            StoryClusterMember m2 = new StoryClusterMember();
            m2.setClusterId(cluster.getId());
            m2.setItemId(i2.getId());
            m2.setJoinedAt(now.minusSeconds(1700));
            m2.setMatchedRule("SIMILARITY");
            m2.setSimilarity(0.93);
            members.save(m2);
        });

        clusterBankService.scheduledSnapshot();

        assertThat(bankVersions.count()).isEqualTo(1);
        var row = bankVersions.findAll().get(0);
        assertThat(row.getMemberCount()).isEqualTo(2);
        assertThat(row.getPayload()).contains("Alpha Wire").contains("Beta Wire");
    }
}
