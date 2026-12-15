package ca.feedline.service;

import ca.feedline.domain.ClusterBankVersion;
import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.domain.StoryCluster;
import ca.feedline.domain.StoryClusterMember;
import ca.feedline.repository.ClusterBankVersionRepository;
import ca.feedline.repository.FeedSourceRepository;
import ca.feedline.repository.ItemRepository;
import ca.feedline.repository.StoryClusterMemberRepository;
import ca.feedline.repository.StoryClusterRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
        "feed.poll-delay=86400000",
        "feed.instrument-backfill.enabled=false",
        "feed.event-type-backfill.enabled=false"
})
class ClusterBankImportanceIntegrationTest {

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

    @Autowired private PlatformTransactionManager txManager;
    @Autowired private FeedSourceRepository feedSources;
    @Autowired private ItemRepository items;
    @Autowired private StoryClusterRepository clusters;
    @Autowired private StoryClusterMemberRepository members;
    @Autowired private ClusterBankVersionRepository bankVersions;
    @Autowired private ClusterBankService clusterBankService;

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void clean() {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.executeWithoutResult(status -> {
            bankVersions.deleteAll();
            members.deleteAll();
            clusters.deleteAll();
            items.deleteAll();
            feedSources.deleteAll();
        });
    }

    @Test
    void bankPayloadCarriesImportanceScoreAndClusterRowIsWritten() throws Exception {
        Long[] ids = new Long[2];
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.executeWithoutResult(status -> {
            Instant now = Instant.parse("2026-12-07T12:00:00Z");
            FeedSource s1 = feedSources.save(new FeedSource("Alpha Wire", "https://alpha.example/rss"));
            FeedSource s2 = feedSources.save(new FeedSource("Beta Wire", "https://beta.example/rss"));

            Item i1 = item(s1, "g1", "Bank of Canada maintains the policy rate", "RATE_DECISION", 1,
                    "CAD", now.minusSeconds(3600), now.minusSeconds(3500));
            i1 = items.save(i1);
            Item i2 = item(s2, "g2", "US nonfarm payrolls fall in November", "EMPLOYMENT_DATA", 1,
                    "USD", now.minusSeconds(3400), now.minusSeconds(3300));
            i2 = items.save(i2);

            StoryCluster cluster = cluster(i1.getId(), now);
            cluster = clusters.save(cluster);
            members.save(member(cluster.getId(), i1.getId(), now.minusSeconds(3000), "REPRESENTATIVE", 1.0));
            members.save(member(cluster.getId(), i2.getId(), now.minusSeconds(2900), "SIMILARITY", 0.9));
            ids[0] = cluster.getId();
            ids[1] = i1.getId();
        });

        clusterBankService.snapshot();

        ClusterBankVersion row = bankVersions.findAll().get(0);
        JsonNode payload = mapper.readTree(row.getPayload());
        int payloadScore = payload.get("importanceScore").asInt();
        assertThat(payloadScore).isGreaterThan(0);

        StoryCluster stored = clusters.findById(ids[0]).orElseThrow();
        assertThat(stored.getImportanceScore()).isEqualTo(payloadScore);
        assertThat(stored.getImportanceVersion()).isEqualTo(ImportanceScoreService.VERSION);
    }

    @Test
    void stateHashChangesWhenScoreChanges() throws Exception {
        Long[] ids = new Long[2];
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.executeWithoutResult(status -> {
            Instant now = Instant.parse("2026-12-07T12:00:00Z");
            FeedSource s1 = feedSources.save(new FeedSource("Alpha Wire", "https://alpha.example/rss"));
            Item i1 = item(s1, "g1", "Central bank holds rates", "", 0, "", now.minusSeconds(3600), now.minusSeconds(3500));
            i1 = items.save(i1);
            StoryCluster cluster = cluster(i1.getId(), now);
            cluster = clusters.save(cluster);
            members.save(member(cluster.getId(), i1.getId(), now.minusSeconds(3000), "REPRESENTATIVE", 1.0));
            ids[0] = cluster.getId();
            ids[1] = i1.getId();
        });

        clusterBankService.snapshot();
        assertThat(bankVersions.count()).isEqualTo(1);
        ClusterBankVersion first = bankVersions.findAll().get(0);
        String hashBefore = first.getStateHash();
        int scoreBefore = mapper.readTree(first.getPayload()).get("importanceScore").asInt();

        clusterBankService.snapshot();
        assertThat(bankVersions.count()).isEqualTo(1);

        tx.executeWithoutResult(status -> {
            Item item = items.findById(ids[1]).orElseThrow();
            item.setEventType("RATE_DECISION");
            item.setEventTypeVersion(1);
            items.save(item);
        });

        clusterBankService.snapshot();
        assertThat(bankVersions.count()).isEqualTo(2);
        ClusterBankVersion latest = bankVersions.findTopByClusterIdOrderByBankedAtDesc(ids[0]).orElseThrow();
        assertThat(latest.getStateHash()).isNotEqualTo(hashBefore);
        int scoreAfter = mapper.readTree(latest.getPayload()).get("importanceScore").asInt();
        assertThat(scoreAfter).isGreaterThan(scoreBefore);
        assertThat(clusters.findById(ids[0]).orElseThrow().getImportanceScore()).isEqualTo(scoreAfter);
    }

    private static Item item(FeedSource source, String guid, String title, String eventType, int version,
                             String instruments, Instant publishedAt, Instant fetchedAt) {
        Item item = new Item();
        item.setSource(source);
        item.setGuid(guid);
        item.setLink("https://example.test/" + guid);
        item.setTitle(title);
        item.setSummary("");
        item.setPublishedAt(publishedAt);
        item.setFetchedAt(fetchedAt);
        item.setEventType(eventType);
        item.setEventTypeVersion(version);
        item.setExtractedInstruments(instruments);
        return item;
    }

    private static StoryCluster cluster(Long representativeItemId, Instant now) {
        StoryCluster cluster = new StoryCluster();
        cluster.setRepresentativeItemId(representativeItemId);
        cluster.setCreatedAt(now.minusSeconds(1800));
        cluster.setFirstSeenAt(now.minusSeconds(3600));
        cluster.setLastSeenAt(now.minusSeconds(3300));
        return cluster;
    }

    private static StoryClusterMember member(Long clusterId, Long itemId, Instant joinedAt,
                                             String rule, double similarity) {
        StoryClusterMember m = new StoryClusterMember();
        m.setClusterId(clusterId);
        m.setItemId(itemId);
        m.setJoinedAt(joinedAt);
        m.setMatchedRule(rule);
        m.setSimilarity(similarity);
        return m;
    }
}
