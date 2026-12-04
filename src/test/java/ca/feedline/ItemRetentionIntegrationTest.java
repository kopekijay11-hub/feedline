package ca.feedline;

import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.domain.StoryCluster;
import ca.feedline.domain.StoryClusterMember;
import ca.feedline.repository.FeedSourceRepository;
import ca.feedline.repository.ItemRepository;
import ca.feedline.repository.StoryClusterMemberRepository;
import ca.feedline.repository.StoryClusterRepository;
import ca.feedline.service.ItemRetentionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(ItemRetentionIntegrationTest.FixedClockConfig.class)
class ItemRetentionIntegrationTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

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
        registry.add("feed.retention.enabled", () -> "true");
        registry.add("feed.retention.batch-size", () -> "2");
        registry.add("feed.retention.item-retention", () -> "90d");
    }

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");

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
    private ItemRetentionService retentionService;

    @BeforeEach
    void clean() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            members.deleteAll();
            clusters.deleteAll();
            items.deleteAll();
            feedSources.deleteAll();
        });
    }

    private Item seedItem(FeedSource source, String guid, Instant fetchedAt) {
        Item item = new Item(source, guid, "https://example.com/" + guid, "Title " + guid,
                "Summary", fetchedAt, fetchedAt);
        return items.save(item);
    }

    @Test
    void retentionDeletesOnlyExpiredItemsInBatches() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            FeedSource source = feedSources.save(new FeedSource("Wire", "https://wire.example/rss"));
            Instant expired = NOW.minusSeconds(100L * 24 * 3600);
            Instant fresh = NOW.minusSeconds(10L * 24 * 3600);
            for (int i = 0; i < 5; i++) {
                seedItem(source, "old-" + i, expired);
            }
            seedItem(source, "new-0", fresh);
            seedItem(source, "new-1", fresh);
        });

        int deleted = retentionService.runRetention();

        assertThat(deleted).isEqualTo(5);
        assertThat(items.count()).isEqualTo(2);
    }

    @Test
    void retentionCascadesClusterWhoseRepresentativeExpires() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            FeedSource source = feedSources.save(new FeedSource("Wire", "https://wire.example/rss"));
            Instant expired = NOW.minusSeconds(100L * 24 * 3600);
            Instant fresh = NOW.minusSeconds(10L * 24 * 3600);
            Item representative = seedItem(source, "rep-old", expired);
            Item member = seedItem(source, "member-new", fresh);

            StoryCluster cluster = new StoryCluster();
            cluster.setRepresentativeItemId(representative.getId());
            cluster.setCreatedAt(expired);
            cluster.setFirstSeenAt(expired);
            cluster.setLastSeenAt(fresh);
            cluster = clusters.save(cluster);

            StoryClusterMember repMember = new StoryClusterMember();
            repMember.setItemId(representative.getId());
            repMember.setClusterId(cluster.getId());
            repMember.setMatchedRule("R1");
            repMember.setSimilarity(1.0);
            repMember.setJoinedAt(expired);
            members.save(repMember);

            StoryClusterMember freshMember = new StoryClusterMember();
            freshMember.setItemId(member.getId());
            freshMember.setClusterId(cluster.getId());
            freshMember.setMatchedRule("R1");
            freshMember.setSimilarity(0.9);
            freshMember.setJoinedAt(fresh);
            members.save(freshMember);
        });

        int deleted = retentionService.runRetention();

        assertThat(deleted).isEqualTo(1);
        assertThat(items.count()).isEqualTo(1);
        assertThat(clusters.count()).isZero();
        assertThat(members.count()).isZero();
    }
}
