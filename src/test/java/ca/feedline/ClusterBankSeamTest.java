package ca.feedline;

import ca.feedline.config.FeedProperties;
import ca.feedline.domain.ClusterBankVersion;
import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.domain.StoryCluster;
import ca.feedline.domain.StoryClusterMember;
import ca.feedline.repository.ClusterBankVersionRepository;
import ca.feedline.repository.ItemRepository;
import ca.feedline.repository.StoryClusterMemberRepository;
import ca.feedline.repository.StoryClusterRepository;
import ca.feedline.service.ClusterBankService;
import ca.feedline.service.SourceCategoryService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ClusterBankSeamTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");
    private static final Instant T1 = Instant.parse("2026-01-01T12:00:00Z");
    private static final Instant T2 = Instant.parse("2026-01-01T12:00:10Z");
    private static final Instant T3 = Instant.parse("2026-01-01T12:01:00Z");
    private static final Instant T4 = Instant.parse("2026-01-01T12:01:10Z");

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void firstSnapshotBanksCurrentState() throws Exception {
        Fixture f = newFixture();
        f.clustersSave(1L, 1L, T1, T2);
        f.clustersSave(2L, 2L, T3, T4);
        f.member(1L, 1L, "R1", 0.8, T1);
        f.member(2L, 1L, "R1", 0.7, T2);
        f.member(2L, 2L, "R1", 0.7, T3);

        int inserted = f.service.snapshot();
        assertThat(inserted).isEqualTo(2);
        assertThat(f.bankVersions).hasSize(2);

        ClusterBankVersion row = rowFor(f, 1L);
        assertThat(row.getFirstSeenAt()).isEqualTo(T1);
        assertThat(row.getLastSeenAt()).isEqualTo(T2);
        assertThat(row.getMemberCount()).isEqualTo(2);
        assertThat(row.isVanished()).isFalse();

        JsonNode payload = mapper.readTree(row.getPayload());
        assertThat(payload.get("representativeTitle").asText()).isEqualTo("Alpha title");
        assertThat(payload.path("members").findValue("itemId").asLong()).isEqualTo(1L);
        boolean sourceSeen = false;
        for (JsonNode s : payload.path("sources")) {
            if ("Alpha Outlet".equals(s.asText())) {
                sourceSeen = true;
            }
        }
        assertThat(sourceSeen).isTrue();
    }

    @Test
    void unchangedStateBanksNothingNew() throws Exception {
        Fixture f = newFixture();
        f.clustersSave(1L, 1L, T1, T2);
        f.member(1L, 1L, "R1", 0.8, T1);
        f.member(2L, 1L, "R1", 0.7, T2);

        int first = f.service.snapshot();
        int second = f.service.snapshot();
        assertThat(first).isEqualTo(1);
        assertThat(second).isEqualTo(0);
        assertThat(f.bankVersions).hasSize(1);
    }

    @Test
    void changedMembershipAppendsNewVersion() throws Exception {
        Fixture f = newFixture();
        f.clustersSave(1L, 1L, T1, T2);
        f.member(1L, 1L, "R1", 0.8, T1);

        assertThat(f.service.snapshot()).isEqualTo(1);
        assertThat(f.bankVersions).hasSize(1);
        ClusterBankVersion first = f.bankVersions.get(0);

        f.member(2L, 1L, "R1", 0.7, T2);
        int inserted = f.service.snapshot();
        assertThat(inserted).isEqualTo(1);
        assertThat(f.bankVersions).hasSize(2);
        ClusterBankVersion latest = f.bankVersions.get(1);
        assertThat(latest.getClusterId()).isEqualTo(1L);
        assertThat(latest.getMemberCount()).isEqualTo(2);
        assertThat(f.bankVersions.get(0)).isSameAs(first);
    }

    @Test
    void vanishedClusterGetsClosingRow() throws Exception {
        Fixture f = newFixture();
        f.clustersSave(1L, 1L, T1, T2);
        f.clustersSave(2L, 2L, T3, T4);
        f.member(1L, 1L, "R1", 0.8, T1);
        f.member(2L, 2L, "R1", 0.7, T3);

        assertThat(f.service.snapshot()).isEqualTo(2);
        assertThat(f.bankVersions).hasSize(2);
        String before = payloadFor(f, 2L);

        f.allClusters.removeIf(c -> c.getId().equals(2L));

        int inserted = f.service.snapshot();
        assertThat(inserted).isEqualTo(1);
        assertThat(f.bankVersions).hasSize(3);
        ClusterBankVersion closing = f.bankVersions.get(2);
        assertThat(closing.getClusterId()).isEqualTo(2L);
        assertThat(closing.isVanished()).isTrue();
        JsonNode closingPayload = mapper.readTree(closing.getPayload());
        JsonNode beforePayload = mapper.readTree(before);
        assertThat(closingPayload.path("vanished").asBoolean()).isTrue();
        assertThat(closingPayload.path("memberCount").asInt()).isEqualTo(beforePayload.path("memberCount").asInt());

        assertThat(f.service.snapshot()).isEqualTo(0);
        assertThat(f.bankVersions).hasSize(3);
    }

    private Fixture newFixture() {
        Fixture f = new Fixture();
        FeedProperties.Source alpha = new FeedProperties.Source("Alpha Outlet", "http://example/alpha");
        alpha.setTags(List.of("news"));
        FeedProperties.Source beta = new FeedProperties.Source("Beta Outlet", "http://example/beta");
        beta.setTags(List.of("finance"));
        FeedProperties props = new FeedProperties();
        props.setSources(List.of(alpha, beta));

        Item itemA = new Item(new FeedSource("Alpha Outlet", "http://example/alpha"), "g-a", "http://example/a",
                "Alpha title", "summary", T1, T1);
        itemA.setId(1L);
        Item itemB = new Item(new FeedSource("Beta Outlet", "http://example/beta"), "g-b", "http://example/b",
                "Beta title", "summary", T2, T2);
        itemB.setId(2L);

        StoryClusterRepository clusters = mock(StoryClusterRepository.class);
        when(clusters.findAll()).thenAnswer(inv -> new ArrayList<>(f.allClusters));
        when(clusters.findById(anyLong())).thenAnswer(inv -> f.allClusters.stream()
                .filter(c -> c.getId().equals(inv.getArgument(0))).findFirst());

        ItemRepository items = mock(ItemRepository.class);
        Map<Long, Item> byId = new HashMap<>();
        byId.put(1L, itemA);
        byId.put(2L, itemB);
        when(items.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(byId.get(inv.getArgument(0))));
        when(items.findAllById(any())).thenAnswer(inv -> {
            List<Long> ids = (List<Long>) inv.getArgument(0);
            List<Item> out = new ArrayList<>();
            for (Long id : ids) {
                Item it = byId.get(id);
                if (it != null) {
                    out.add(it);
                }
            }
            return out;
        });

        StoryClusterMemberRepository members = mock(StoryClusterMemberRepository.class);
        when(members.findByClusterId(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            List<StoryClusterMember> out = new ArrayList<>();
            for (StoryClusterMember m : f.allMembers) {
                if (m.getClusterId().equals(id)) {
                    out.add(m);
                }
            }
            return out;
        });

        ClusterBankVersionRepository bank = mock(ClusterBankVersionRepository.class);
        when(bank.save(any(ClusterBankVersion.class))).thenAnswer(inv -> {
            f.bankVersions.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
        when(bank.findTopByClusterIdOrderByBankedAtDesc(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            ClusterBankVersion latest = null;
            for (ClusterBankVersion v : f.bankVersions) {
                if (v.getClusterId() == id && (latest == null
                        || !v.getBankedAt().isBefore(latest.getBankedAt()))) {
                    latest = v;
                }
            }
            return Optional.ofNullable(latest);
        });
        when(bank.findBankedClusterIds()).thenAnswer(inv -> {
            List<Long> ids = new ArrayList<>();
            for (ClusterBankVersion v : f.bankVersions) {
                if (!ids.contains(v.getClusterId())) {
                    ids.add(v.getClusterId());
                }
            }
            return ids;
        });
        when(bank.countByVanishedFalse()).thenAnswer(inv -> f.bankVersions.stream()
                .filter(v -> !v.isVanished()).count());

        SourceCategoryService categories = mock(SourceCategoryService.class);
        when(categories.categoryForSourceName(anyString())).thenReturn("news");

        f.service = new ClusterBankService(clusters, members, items, bank, categories, props,
                Clock.fixed(NOW, ZoneOffset.UTC));
        return f;
    }

    private static class Fixture {
        final List<StoryCluster> allClusters = new ArrayList<>();
        final List<StoryClusterMember> allMembers = new ArrayList<>();
        final List<ClusterBankVersion> bankVersions = new ArrayList<>();
        ClusterBankService service;

        void clustersSave(Long id, Long rep, Instant first, Instant last) {
            StoryCluster c = new StoryCluster();
            c.setId(id);
            c.setRepresentativeItemId(rep);
            c.setFirstSeenAt(first);
            c.setLastSeenAt(last);
            allClusters.add(c);
        }

        void member(Long itemId, Long clusterId, String rule, double sim, Instant joined) {
            StoryClusterMember m = new StoryClusterMember();
            m.setItemId(itemId);
            m.setClusterId(clusterId);
            m.setMatchedRule(rule);
            m.setSimilarity(sim);
            m.setJoinedAt(joined);
            allMembers.add(m);
        }
    }

    private ClusterBankVersion rowFor(Fixture f, Long clusterId) {
        return f.bankVersions.stream().filter(v -> v.getClusterId() == clusterId).findFirst()
                .orElseThrow();
    }

    private String payloadFor(Fixture f, Long clusterId) {
        return rowFor(f, clusterId).getPayload();
    }
}
