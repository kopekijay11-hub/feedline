package ca.feedline;

import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.domain.StoryCluster;
import ca.feedline.domain.StoryClusterMember;
import ca.feedline.repository.FeedSourceRepository;
import ca.feedline.repository.ItemRepository;
import ca.feedline.repository.StoryClusterMemberRepository;
import ca.feedline.repository.StoryClusterRepository;
import ca.feedline.service.StoryClusterService;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class StoryClusterSeamTest {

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
        registry.add("feed.cluster.enabled", () -> "true");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StoryClusterService service;

    @Autowired
    private FeedSourceRepository sources;

    @Autowired
    private ItemRepository items;

    @Autowired
    private StoryClusterRepository clusters;

    @Autowired
    private StoryClusterMemberRepository members;

    private final ObjectMapper mapper = new ObjectMapper();
    private final Instant base = Instant.now();

    @BeforeEach
    @AfterEach
    void clean() {
        members.deleteAllInBatch();
        clusters.deleteAllInBatch();
        items.deleteAllInBatch();
        sources.deleteAllInBatch();
    }

    private FeedSource src(String name) {
        FeedSource s = new FeedSource(name, "http://example/" + name);
        return sources.save(s);
    }

    private Item it(FeedSource source, String guid, String title, String summary, Instant fetchedAt) {
        Item i = new Item(source, guid, "http://example/" + guid, title, summary, fetchedAt, fetchedAt);
        return items.save(i);
    }

    private void pass() {
        service.scheduledPass();
    }

    @Test
    void sameSourceNearIdenticalDoesNotCluster() throws Exception {
        FeedSource s = src("Same Source");
        Instant t = base;
        it(s, "g-1", "Major market move shakes investors", "(AP) markets up", t);
        it(s, "g-2", "Major market move shakes investors", "(AP) markets up", t.plusSeconds(10));

        pass();

        assertThat(clusters.findAll()).isEmpty();
        assertThat(members.findAll()).isEmpty();
    }

    @Test
    void r1ExactJaccardClusters() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        Instant t = base;
        it(a, "g-a", "alpha beta gamma delta", "summary", t);
        it(b, "g-b", "alpha beta gamma epsilon", "summary", t.plusSeconds(1));

        pass();

        assertThat(clusters.findAll()).hasSize(1);
        assertThat(members.findAll()).hasSize(2);
    }

    @Test
    void r1JustBelowDoesNotCluster() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        Instant t = base;
        it(a, "g-a", "alpha beta gamma delta", "summary", t);
        it(b, "g-b", "alpha beta gamma epsilon zeta", "summary", t.plusSeconds(1));

        pass();

        assertThat(clusters.findAll()).isEmpty();
    }

    @Test
    void r2SameCreditWeakHeadlineClusters() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        Instant t = base;
        it(a, "g-a", "alpha beta", "(AP) story", t);
        it(b, "g-b", "alpha beta gamma delta epsilon", "(AP) story", t.plusSeconds(1));

        pass();

        assertThat(clusters.findAll()).hasSize(1);
        StoryClusterMember m = members.findAll().get(0);
        assertThat(m.getMatchedRule()).isEqualTo("R2");
    }

    @Test
    void r2SameCreditWeakHeadlineBelowThresholdDoesNotCluster() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        Instant t = base;
        it(a, "g-a", "alpha beta", "(AP) story", t);
        it(b, "g-b", "alpha beta gamma delta epsilon zeta", "(AP) story", t.plusSeconds(1));

        pass();

        assertThat(clusters.findAll()).isEmpty();
    }

    @Test
    void r2DifferentCreditDoesNotCluster() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        Instant t = base;
        it(a, "g-a", "alpha beta", "(AP) story", t);
        it(b, "g-b", "gamma delta", "(Reuters) story", t.plusSeconds(1));

        pass();

        assertThat(clusters.findAll()).isEmpty();
    }

    @Test
    void windowEdge49HoursNo47HoursYes() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        Instant t = base;
        it(a, "g-a", "unique breaking headline here", "summary", t);
        it(b, "g-b", "unique breaking headline here", "summary", t.plusSeconds(49L * 3600));

        pass();
        assertThat(clusters.findAll()).isEmpty();

        members.deleteAllInBatch();
        clusters.deleteAllInBatch();
        items.deleteAllInBatch();

        it(a, "g-c", "unique breaking headline here", "summary", t);
        it(b, "g-d", "unique breaking headline here", "summary", t.plusSeconds(47L * 3600));

        pass();
        assertThat(clusters.findAll()).hasSize(1);
        assertThat(members.findAll()).hasSize(2);
    }

    @Test
    void threeOutletsOneStoryRepresentativeEarliest() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        FeedSource c = src("Gamma Outlet");
        Instant t = base;
        Item ia = it(a, "g-a", "unique breaking headline here", "summary", t);
        Item ib = it(b, "g-b", "unique breaking headline here", "summary", t.plusSeconds(1));
        Item ic = it(c, "g-c", "unique breaking headline here", "summary", t.plusSeconds(2));

        pass();

        assertThat(clusters.findAll()).hasSize(1);
        StoryCluster cluster = clusters.findAll().get(0);
        assertThat(cluster.getRepresentativeItemId()).isEqualTo(ia.getId());
        List<StoryClusterMember> ms = members.findByClusterId(cluster.getId());
        assertThat(ms).hasSize(3);
    }

    @Test
    void bridgeMergeIntoLowerClusterId() throws Exception {
        FeedSource s1 = src("One");
        FeedSource s2 = src("Two");
        FeedSource s3 = src("Three");
        FeedSource s4 = src("Four");
        FeedSource s5 = src("Five");
        Instant t = base;
        Item i1 = it(s1, "g-1", "alpha beta", "(AP) story", t);
        it(s2, "g-2", "alpha beta gamma delta epsilon", "(AP) story", t.plusSeconds(1));
        it(s3, "g-3", "gamma delta zeta", "(AP) story", t.plusSeconds(2));
        it(s4, "g-4", "gamma delta kappa lambda mu", "(AP) story", t.plusSeconds(3));
        Item c = it(s5, "g-5", "alpha beta gamma delta", "(AP) story", t.plusSeconds(10));

        pass();

        assertThat(clusters.findAll()).hasSize(1);
        StoryCluster cluster = clusters.findAll().get(0);
        List<StoryClusterMember> ms = members.findByClusterId(cluster.getId());
        assertThat(ms).hasSize(5);
        assertThat(cluster.getRepresentativeItemId()).isEqualTo(i1.getId());
    }

    @Test
    void idempotentSecondPassDoesNotChangeTables() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        Instant t = base;
        it(a, "g-a", "unique breaking headline here", "summary", t);
        it(b, "g-b", "unique breaking headline here", "summary", t.plusSeconds(1));

        pass();
        int clusters1 = clusters.findAll().size();
        int members1 = members.findAll().size();

        pass();
        assertThat(clusters.findAll().size()).isEqualTo(clusters1);
        assertThat(members.findAll().size()).isEqualTo(members1);
    }

    @Test
    void windowPreFilterBoundsSubjectsAndClusters() {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        FeedSource c = src("Gamma Outlet");
        FeedSource d = src("Delta Outlet");
        FeedSource e = src("Epsilon Outlet");
        FeedSource f = src("Zeta Outlet");
        Instant now = Instant.now();

        // in-window pair: should form a cluster exactly as before
        it(a, "g-in-1", "shared in window headline", "summary", now.minusSeconds(3600));
        it(b, "g-in-2", "shared in window headline", "summary", now.minusSeconds(1800));

        // far out-of-window pair: would cluster today, must not even be considered
        Item out1 = it(c, "g-out-1", "shared out of window headline", "summary", now.minusSeconds(200 * 3600));
        Item out2 = it(d, "g-out-2", "shared out of window headline", "summary", now.minusSeconds(199 * 3600));

        // existing in-window cluster plus an in-window item that should join it
        Item existingMember = it(e, "g-ex-1", "existing cluster headline", "summary", now.minusSeconds(3600));
        Item joiner = it(f, "g-ex-2", "existing cluster headline", "summary", now.minusSeconds(600));

        StoryCluster existing = new StoryCluster();
        existing.setRepresentativeItemId(existingMember.getId());
        existing.setCreatedAt(existingMember.getFetchedAt());
        existing.setFirstSeenAt(existingMember.getFetchedAt());
        existing.setLastSeenAt(existingMember.getFetchedAt());
        clusters.save(existing);
        StoryClusterMember em = new StoryClusterMember();
        em.setClusterId(existing.getId());
        em.setItemId(existingMember.getId());
        em.setMatchedRule("R1");
        em.setSimilarity(1.0);
        em.setJoinedAt(now);
        members.save(em);

        Logger logger = (Logger) LoggerFactory.getLogger(StoryClusterService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            pass();
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }

        // In-window behaviour preserved: the pair formed a cluster and the
        // joiner joined the existing in-window cluster (two clusters, four members).
        assertThat(clusters.findAll()).hasSize(2);
        assertThat(members.findByClusterId(existing.getId())).hasSize(2);

        // Out-of-window items were never considered.
        Set<Long> memberItemIds = members.findAll().stream()
                .map(StoryClusterMember::getItemId).collect(Collectors.toSet());
        assertThat(memberItemIds).doesNotContain(out1.getId(), out2.getId());

        // Items considered equals the in-window unclustered count: in-1, in-2, joiner.
        String completion = appender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .filter(m -> m.startsWith("Story cluster pass completed"))
                .findFirst().orElseThrow();
        assertThat(completion).contains("items considered: 3");
    }

    @Test
    void apiListShapeAndOrdering() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        FeedSource c = src("Gamma Outlet");
        FeedSource d = src("Delta Outlet");
        Instant t = Instant.now();
        it(a, "g-a", "alpha story one", "(AP) news", t);
        it(b, "g-b", "alpha story two", "(AP) news", t.plusSeconds(1));
        it(c, "g-c", "beta story three", "(Reuters) news", t.plusSeconds(2));
        it(d, "g-d", "beta story four", "(Reuters) news", t.plusSeconds(3));

        pass();

        JsonNode res = getJson("/api/v1/clusters");
        assertThat(res.isArray()).isTrue();
        assertThat(res.size()).isEqualTo(2);
        assertThat(res.get(0).get("memberCount").asInt()).isEqualTo(2);
        assertThat(res.get(1).get("memberCount").asInt()).isEqualTo(2);
        JsonNode first = res.get(0);
        assertThat(first.get("id")).isNotNull();
        assertThat(first.get("representativeTitle")).isNotNull();
        assertThat(first.get("representativeItemId")).isNotNull();
        assertThat(first.get("memberCount").asInt()).isEqualTo(2);
        assertThat(first.get("sourceNames").isArray()).isTrue();
        assertThat(first.get("firstSeenAt")).isNotNull();
        assertThat(first.get("lastSeenAt")).isNotNull();
    }

    @Test
    void apiDetailMembersOrderedAndUnknown404() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        Instant t = Instant.now();
        Item ia = it(a, "g-a", "shared breaking headline", "(AP) news", t);
        Item ib = it(b, "g-b", "shared breaking headline", "(AP) news", t.plusSeconds(1));

        pass();

        Long clusterId = clusters.findAll().get(0).getId();
        JsonNode res = getJson("/api/v1/clusters/" + clusterId);
        assertThat(res.get("id").asLong()).isEqualTo(clusterId);
        JsonNode membersNode = res.get("members");
        assertThat(membersNode).hasSize(2);
        assertThat(membersNode.get(0).get("itemId").asLong()).isEqualTo(ia.getId());
        assertThat(membersNode.get(1).get("itemId").asLong()).isEqualTo(ib.getId());
        assertThat(membersNode.get(0).get("sourceName").asText()).isEqualTo("Alpha Outlet");
        assertThat(membersNode.get(0).get("title").asText()).isEqualTo("shared breaking headline");

        mockMvc.perform(get("/api/v1/clusters/999999"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void apiUnknownQueryParam400AndSinceHoursCap() throws Exception {
        mockMvc.perform(get("/api/v1/clusters?bogus=1"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"));

        JsonNode res = getJson("/api/v1/clusters?sinceHours=1000");
        assertThat(res.isArray()).isTrue();
    }

    @Test
    void itemDtoClusterIdNullBeforeSetAfter() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        Instant t = base;
        Item ia = it(a, "g-a", "unique breaking headline here", "summary", t);
        Item ib = it(b, "g-b", "unique breaking headline here", "summary", t.plusSeconds(1));

        JsonNode before = getJson("/api/v1/items?size=100");
        JsonNode beforeNode = findItem(before, ia.getId());
        assertThat(beforeNode.path("clusterId").isMissingNode() || beforeNode.get("clusterId") == null || beforeNode.get("clusterId").isNull()).isTrue();

        pass();

        JsonNode after = getJson("/api/v1/items?size=100");
        assertThat(findItem(after, ia.getId()).get("clusterId").asLong()).isNotNull();
        assertThat(findItem(after, ib.getId()).get("clusterId").asLong()).isEqualTo(
                clusters.findAll().get(0).getId());
    }

    @Test
    void itemDtoClusterSizeMatchesMemberCount() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        FeedSource c = src("Gamma Outlet");
        Instant t = base;
        Item ia = it(a, "g-a", "unique breaking headline here", "summary", t);
        Item ib = it(b, "g-b", "unique breaking headline here", "summary", t.plusSeconds(1));
        Item ic = it(c, "g-c", "unique breaking headline here", "summary", t.plusSeconds(2));
        Item un = it(a, "g-u", "unrelated story about nothing in particular", "summary", t);

        pass();

        Long clusterId = clusters.findAll().get(0).getId();
        int memberCount = members.findByClusterId(clusterId).size();
        assertThat(memberCount).isEqualTo(3);

        JsonNode after = getJson("/api/v1/items?size=100");
        for (JsonNode node : after.get("items")) {
            Long id = node.get("id").asLong();
            if (List.of(ia.getId(), ib.getId(), ic.getId()).contains(id)) {
                assertThat(node.get("clusterId").asLong()).isEqualTo(clusterId);
                assertThat(node.get("clusterSize").asInt()).isEqualTo(memberCount);
            } else if (id.equals(un.getId())) {
                assertThat(node.path("clusterId").isMissingNode() || node.get("clusterId") == null || node.get("clusterId").isNull()).isTrue();
                assertThat(node.path("clusterSize").isMissingNode() || node.get("clusterSize") == null || node.get("clusterSize").isNull()).isTrue();
            }
        }
    }

    @Test
    void sqlBoundedPassMatchesInMemoryOutcomeOnMixedAgeDataset() {
        int windowHours = 48;
        Instant now = Instant.now();
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        FeedSource c = src("Gamma Outlet");
        FeedSource d = src("Delta Outlet");
        FeedSource e = src("Epsilon Outlet");
        FeedSource f = src("Zeta Outlet");
        FeedSource g = src("Eta Outlet");
        FeedSource h = src("Theta Outlet");

        // in-window pair: clusters exactly as before
        it(a, "w-1", "shared window headline", "summary", now.minus(Duration.ofHours(3)));
        it(b, "w-2", "shared window headline", "summary", now.minus(Duration.ofHours(2)));

        // existing cluster last seen between W and 2W ago: still matchable. Its
        // only member is outside the subject window but must stay loaded for
        // representative/first-seen metadata.
        Item oldMember = it(c, "mix-old", "existing mixed headline", "summary", now.minus(Duration.ofHours(72)));
        StoryCluster existing = new StoryCluster();
        existing.setRepresentativeItemId(oldMember.getId());
        existing.setCreatedAt(oldMember.getFetchedAt());
        existing.setFirstSeenAt(oldMember.getFetchedAt());
        existing.setLastSeenAt(oldMember.getFetchedAt());
        clusters.save(existing);
        members.save(member(existing.getId(), oldMember.getId(), now));
        it(d, "mix-join", "existing mixed headline", "summary", now.minus(Duration.ofHours(30)));

        pass();
        List<String> inMemoryOutcome = clusterOutcome(now.minus(Duration.ofHours(windowHours * 2L)));

        assertThat(clusters.findAll()).hasSize(2);
        StoryCluster mixed = clusters.findById(existing.getId()).orElseThrow();
        assertThat(mixed.getRepresentativeItemId()).isEqualTo(oldMember.getId());
        assertThat(mixed.getFirstSeenAt()).isEqualTo(items.findById(oldMember.getId()).orElseThrow().getFetchedAt());
        assertThat(members.findByClusterId(mixed.getId())).hasSize(2);

        // rows the in-memory window bounds ignore: a pair between W and 2W old
        // (must not become subjects) and a cluster whose last member is older
        // than 2W (must not be loaded as a state)
        Item oldA = it(e, "old-1", "shared forgotten headline", "summary", now.minus(Duration.ofHours(60)));
        Item oldB = it(f, "old-2", "shared forgotten headline", "summary", now.minus(Duration.ofHours(59)));
        Item stale1 = it(g, "stale-1", "stale cluster headline", "summary",
                now.minus(Duration.ofHours(windowHours * 2L + 10)));
        Item stale2 = it(h, "stale-2", "stale cluster headline", "summary",
                now.minus(Duration.ofHours(windowHours * 2L + 9)));
        StoryCluster stale = new StoryCluster();
        stale.setRepresentativeItemId(stale1.getId());
        stale.setCreatedAt(stale1.getFetchedAt());
        stale.setFirstSeenAt(stale1.getFetchedAt());
        stale.setLastSeenAt(stale2.getFetchedAt());
        clusters.save(stale);
        members.save(member(stale.getId(), stale1.getId(), now));
        members.save(member(stale.getId(), stale2.getId(), now));

        pass();
        List<String> sqlBoundedOutcome = clusterOutcome(now.minus(Duration.ofHours(windowHours * 2L)));

        assertThat(sqlBoundedOutcome).isEqualTo(inMemoryOutcome);
        assertThat(members.findAll().stream().map(StoryClusterMember::getItemId))
                .doesNotContain(oldA.getId(), oldB.getId());
        StoryCluster staleAfter = clusters.findById(stale.getId()).orElseThrow();
        assertThat(staleAfter.getLastSeenAt()).isEqualTo(items.findById(stale2.getId()).orElseThrow().getFetchedAt());
        assertThat(members.findByClusterId(stale.getId())).hasSize(2);
        assertThat(clusters.findAll()).hasSize(3);
    }

    private StoryClusterMember member(Long clusterId, Long itemId, Instant at) {
        StoryClusterMember m = new StoryClusterMember();
        m.setClusterId(clusterId);
        m.setItemId(itemId);
        m.setMatchedRule("R1");
        m.setSimilarity(1.0);
        m.setJoinedAt(at);
        return m;
    }

    private List<String> clusterOutcome(Instant matchFloor) {
        List<String> out = new java.util.ArrayList<>();
        for (StoryCluster c : clusters.findAll()) {
            if (c.getLastSeenAt().isBefore(matchFloor)) {
                continue;
            }
            List<String> guids = members.findByClusterId(c.getId()).stream()
                    .map(m -> items.findById(m.getItemId()).orElseThrow().getGuid())
                    .sorted()
                    .toList();
            String rep = items.findById(c.getRepresentativeItemId()).orElseThrow().getGuid();
            out.add(guids + " rep=" + rep + " first=" + c.getFirstSeenAt() + " last=" + c.getLastSeenAt());
        }
        out.sort(String::compareTo);
        return out;
    }

    private JsonNode getJson(String path) throws Exception {
        return mapper.readTree(mockMvc.perform(get(path)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    private JsonNode findItem(JsonNode page, Long itemId) {
        for (JsonNode node : page.get("items")) {
            if (node.get("id").asLong() == itemId) {
                return node;
            }
        }
        throw new AssertionError("item " + itemId + " not found");
    }

    private Long s1ItemId(FeedSource s) {
        return items.findBySourceIdOrderByFetchedAtDesc(s.getId()).stream()
                .findFirst().map(Item::getId).orElse(null);
    }



    @Test
    void recencyBeatsSize() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        FeedSource c = src("Gamma Outlet");
        FeedSource d = src("Delta Outlet");
        FeedSource e = src("Epsilon Outlet");
        Instant t = Instant.now();
        it(a, "g-a", "older big headline", "(AP) news", t);
        it(b, "g-b", "older big headline", "(AP) news", t.plusSeconds(1));
        it(c, "g-c", "older big headline", "(AP) news", t.plusSeconds(2));
        it(d, "g-d", "newer small headline", "(Reuters) news", t.plusSeconds(10));
        it(e, "g-e", "newer small headline", "(Reuters) news", t.plusSeconds(11));

        pass();

        JsonNode res = getJson("/api/v1/clusters");
        assertThat(res.size()).isEqualTo(2);
        assertThat(res.get(0).get("sourceNames").size()).isEqualTo(2);
        assertThat(res.get(1).get("sourceNames").size()).isEqualTo(3);
    }

    @Test
    void idBreaksTimeTie() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        FeedSource c = src("Gamma Outlet");
        FeedSource d = src("Delta Outlet");
        FeedSource e = src("Epsilon Outlet");
        Instant t = Instant.now();
        it(a, "g-a", "tied big headline", "(AP) news", t);
        it(b, "g-b", "tied big headline", "(AP) news", t);
        it(c, "g-c", "tied big headline", "(AP) news", t);
        it(d, "g-d", "tied small headline", "(Reuters) news", t);
        it(e, "g-e", "tied small headline", "(Reuters) news", t);

        pass();

        JsonNode res = getJson("/api/v1/clusters");
        assertThat(res.size()).isEqualTo(2);
        assertThat(res.get(0).get("id").asLong()).isGreaterThan(res.get(1).get("id").asLong());
    }

    @Test
    void jobItemsDoNotClusterWithMatchingNews() throws Exception {
        FeedSource jobA = src("We Work Remotely");
        FeedSource jobB = src("Canada Job Bank");
        FeedSource news = src("Alpha Outlet");
        Instant t = base;
        Item job1 = it(jobA, "job-1", "remote senior developer position opens now", "hiring", t);
        Item job2 = it(jobB, "job-2", "remote senior developer position opens now", "hiring", t.plusSeconds(1));
        it(news, "news-1", "remote senior developer position opens now", "hiring", t.plusSeconds(2));

        pass();

        assertThat(clusters.findAll()).isEmpty();
        assertThat(members.findAll()).isEmpty();

        JsonNode jobs = getJson("/api/v1/items?category=Jobs&size=100");
        assertThat(jobs.get("total").asLong()).isEqualTo(2);
        assertThat(findItem(jobs, job1.getId()).get("clusterId").isNull()).isTrue();
        assertThat(findItem(jobs, job2.getId()).get("clusterId").isNull()).isTrue();
    }

    @Test
    void jobItemsNeverJoinExistingNewsCluster() throws Exception {
        FeedSource a = src("Alpha Outlet");
        FeedSource b = src("Beta Outlet");
        FeedSource job = src("We Work Remotely");
        Instant t = base;
        it(a, "n1", "shared hiring news headline here", "summary", t);
        it(b, "n2", "shared hiring news headline here", "summary", t.plusSeconds(1));
        pass();
        assertThat(clusters.findAll()).hasSize(1);
        Long clusterId = clusters.findAll().get(0).getId();

        Item job1 = it(job, "job-1", "shared hiring news headline here", "summary", t.plusSeconds(10));
        pass();

        assertThat(clusters.findAll()).hasSize(1);
        assertThat(members.findByClusterId(clusterId)).hasSize(2);
        assertThat(members.findAll().stream().map(StoryClusterMember::getItemId))
                .doesNotContain(job1.getId());
        JsonNode all = getJson("/api/v1/items?size=100");
        assertThat(findItem(all, job1.getId()).get("clusterId").isNull()).isTrue();
    }

    @Test
    void existingJobClusterIsUntouchedAndHiddenFromNewsSections() throws Exception {
        FeedSource jobA = src("We Work Remotely");
        FeedSource jobB = src("Canada Job Bank");
        FeedSource news = src("Alpha Outlet");
        Instant t = base;
        Item j1 = it(jobA, "job-1", "legacy job posting headline here", "summary", t);
        Item j2 = it(jobB, "job-2", "legacy job posting headline here", "summary", t.plusSeconds(1));
        StoryCluster cluster = new StoryCluster();
        cluster.setRepresentativeItemId(j1.getId());
        cluster.setCreatedAt(t);
        cluster.setFirstSeenAt(t);
        cluster.setLastSeenAt(t.plusSeconds(1));
        clusters.save(cluster);
        members.save(member(cluster.getId(), j1.getId(), t));
        members.save(member(cluster.getId(), j2.getId(), t.plusSeconds(1)));

        it(news, "news-1", "legacy job posting headline here", "summary", t.plusSeconds(2));
        Instant lastSeenBefore = clusters.findById(cluster.getId()).orElseThrow().getLastSeenAt();

        pass();

        assertThat(clusters.findById(cluster.getId())).isPresent();
        assertThat(members.findByClusterId(cluster.getId())).hasSize(2);
        assertThat(clusters.findById(cluster.getId()).orElseThrow().getLastSeenAt())
                .isEqualTo(lastSeenBefore);
        JsonNode res = getJson("/api/v1/clusters?sinceHours=48&sort=recent");
        assertThat(res.size()).isZero();

        Item job3 = it(src("Canada Job Bank Remote"), "job-3", "brand new job posting headline here", "summary", t.plusSeconds(3));
        pass();

        assertThat(clusters.findAll()).hasSize(1);
        assertThat(members.findByClusterId(cluster.getId())).hasSize(2);
        assertThat(members.findAll().stream().map(StoryClusterMember::getItemId))
                .doesNotContain(job3.getId());
    }

    @Test
    void jobsApiReturnsPostingsAndKeywordFilter() throws Exception {
        FeedSource jobA = src("We Work Remotely");
        FeedSource jobB = src("Canada Job Bank");
        FeedSource news = src("Alpha Outlet");
        Instant t = Instant.now();
        Item j1 = it(jobA, "job-1", "Senior Java developer at Acme", "Build microservices and cloud platforms", t);
        Item j2 = it(jobB, "job-2", "Registered nurse in Toronto", "Patient care and staffing", t.plusSeconds(1));
        it(news, "news-1", "Senior Java developer at Acme", "Build microservices and cloud platforms", t.plusSeconds(2));

        JsonNode all = getJson("/api/v1/items?category=Jobs&size=100");
        assertThat(all.get("total").asLong()).isEqualTo(2);
        assertThat(all.get("items")).hasSize(2);
        assertThat(all.get("items").toString()).doesNotContain("news-1");

        JsonNode filtered = getJson("/api/v1/items?category=Jobs&q=microservices&size=100");
        assertThat(filtered.get("total").asLong()).isEqualTo(1);
        assertThat(findItem(filtered, j1.getId()).get("title").asText()).contains("Java");
        assertThat(filtered.get("items")).hasSize(1);

        JsonNode none = getJson("/api/v1/items?category=Jobs&q=doesnotexist&size=100");
        assertThat(none.get("total").asLong()).isZero();

        JsonNode unfiltered = getJson("/api/v1/items?size=100");
        assertThat(unfiltered.get("total").asLong()).isEqualTo(3);

        mockMvc.perform(get("/api/v1/items")
                        .param("category", "Jobs")
                        .param("source", String.valueOf(jobA.getId())))
                .andExpect(status().isBadRequest());
    }
}
