package ca.feedline.service;

import ca.feedline.config.FeedProperties;
import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.domain.StoryCluster;
import ca.feedline.domain.StoryClusterMember;
import ca.feedline.dto.ClusterSummaryDto;
import ca.feedline.repository.ItemRepository;
import ca.feedline.repository.StoryClusterMemberRepository;
import ca.feedline.repository.StoryClusterRepository;
import ca.feedline.web.ClustersController;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ListClustersOrderingTest {

    private static final Instant NOW = Instant.parse("2026-12-15T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final Set<String> OFFICIALS = Set.of(
            "Federal Reserve Press Releases", "Bank of Canada Press Releases", "ECB Press Releases",
            "Bank of England News", "Bank of Japan News", "SNB News", "RBA Media Releases");

    private final List<StoryCluster> clusters = new ArrayList<>();
    private final List<StoryClusterMember> members = new ArrayList<>();
    private final Map<Long, Item> items = new HashMap<>();

    private StoryClusterService service() {
        StoryClusterRepository clusterRepo = mock(StoryClusterRepository.class);
        when(clusterRepo.findByLastSeenAtGreaterThanEqual(any())).thenAnswer(inv -> {
            Instant cutoff = inv.getArgument(0);
            List<StoryCluster> out = new ArrayList<>();
            for (StoryCluster c : clusters) {
                if (!c.getLastSeenAt().isBefore(cutoff)) {
                    out.add(c);
                }
            }
            return out;
        });

        StoryClusterMemberRepository memberRepo = mock(StoryClusterMemberRepository.class);
        when(memberRepo.findByClusterId(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            List<StoryClusterMember> out = new ArrayList<>();
            for (StoryClusterMember m : members) {
                if (m.getClusterId().equals(id)) {
                    out.add(m);
                }
            }
            return out;
        });

        ItemRepository itemRepo = mock(ItemRepository.class);
        when(itemRepo.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(items.get(inv.getArgument(0))));

        return new StoryClusterService(itemRepo, clusterRepo, memberRepo, new FeedProperties(), CLOCK,
                new ImportanceScoreService(OFFICIALS));
    }

    private void cluster(long id, Instant lastSeen, int importanceScore, int memberCount, String sourcePrefix) {
        StoryCluster c = new StoryCluster();
        c.setId(id);
        c.setCreatedAt(lastSeen);
        c.setFirstSeenAt(lastSeen);
        c.setLastSeenAt(lastSeen);
        c.setImportanceScore(importanceScore);
        c.setImportanceVersion(ImportanceScoreService.VERSION);
        clusters.add(c);
        for (int i = 0; i < memberCount; i++) {
            long itemId = id * 1000 + i;
            Item item = new Item(new FeedSource(sourcePrefix + " " + i, "https://example.test/" + itemId),
                    "guid-" + itemId, "https://example.test/" + itemId, "title " + itemId, "summary",
                    lastSeen, lastSeen);
            item.setId(itemId);
            items.put(itemId, item);
            StoryClusterMember m = new StoryClusterMember();
            m.setClusterId(id);
            m.setItemId(itemId);
            m.setMatchedRule("R1");
            m.setSimilarity(1.0);
            m.setJoinedAt(lastSeen);
            members.add(m);
        }
        c.setRepresentativeItemId(id * 1000);
    }

    private void clusterWithSources(long id, Instant lastSeen, String... sourceNames) {
        StoryCluster c = new StoryCluster();
        c.setId(id);
        c.setCreatedAt(lastSeen);
        c.setFirstSeenAt(lastSeen);
        c.setLastSeenAt(lastSeen);
        c.setImportanceScore(0);
        c.setImportanceVersion(ImportanceScoreService.VERSION);
        clusters.add(c);
        for (int i = 0; i < sourceNames.length; i++) {
            long itemId = id * 1000 + i;
            Item item = new Item(new FeedSource(sourceNames[i], "https://example.test/" + itemId),
                    "guid-" + itemId, "https://example.test/" + itemId, "title " + itemId, "summary",
                    lastSeen, lastSeen);
            item.setId(itemId);
            items.put(itemId, item);
            StoryClusterMember m = new StoryClusterMember();
            m.setClusterId(id);
            m.setItemId(itemId);
            m.setMatchedRule("R1");
            m.setSimilarity(1.0);
            m.setJoinedAt(lastSeen);
            members.add(m);
        }
        c.setRepresentativeItemId(id * 1000);
    }

    @Test
    void recentSortOrdersByLastSeenThenSourceCountThenMemberCountThenId() {
        Instant t = NOW.minusSeconds(3600);
        clusterWithSources(10L, t.minusSeconds(60), "Old");
        clusterWithSources(50L, t.plusSeconds(60), "Fresh");
        clusterWithSources(31L, t, "A", "A", "B");
        clusterWithSources(30L, t, "A", "B");
        clusterWithSources(20L, t, "Solo", "Solo");
        clusterWithSources(41L, t, "Solo");
        clusterWithSources(40L, t, "Solo");

        List<ClusterSummaryDto> out = service().listClusters(48, "recent");

        assertThat(out).extracting(ClusterSummaryDto::id)
                .containsExactly(50L, 31L, 30L, 20L, 41L, 40L, 10L);
    }

    @Test
    void freshImportantStoryTopsStaleMoreImportantStory() {
        cluster(1L, NOW.minusSeconds(30 * 3600), 200, 1, "Stale");
        cluster(2L, NOW.minusSeconds(3600), 25, 1, "Fresh");

        List<ClusterSummaryDto> out = service().listClusters(48, "importance");

        assertThat(out).isNotEmpty();
        assertThat(out.get(0).id()).isEqualTo(2L);
    }

    @Test
    void highVolumeLowImportanceDoesNotTopFreshOfficialStory() {
        cluster(3L, NOW.minusSeconds(3600), 18, 30, "Volume");
        cluster(4L, NOW.minusSeconds(3600), 40, 1, "Federal Reserve Press Releases");

        List<ClusterSummaryDto> out = service().listClusters(48, "importance");

        assertThat(out).isNotEmpty();
        assertThat(out.get(0).id()).isEqualTo(4L);
    }

    @Test
    void publishedSortOrdersByMemberCount() {
        cluster(5L, NOW.minusSeconds(3600), 6, 2, "Newer");
        cluster(6L, NOW.minusSeconds(3 * 3600), 6, 5, "Bigger");

        List<ClusterSummaryDto> out = service().listClusters(48, "published");

        assertThat(out).isNotEmpty();
        assertThat(out.get(0).id()).isEqualTo(6L);
        assertThat(out.get(0).memberCount()).isEqualTo(5);
    }

    @Test
    void unrecognizedSortValueIsRefused() {
        ClustersController controller = new ClustersController(service());

        ResponseEntity<?> response = controller.list(48, "bogus");

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).isInstanceOf(ProblemDetail.class);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("Invalid sort");
        assertThat(problem.getDetail()).contains("importance").contains("published").contains("recent");
    }
}
