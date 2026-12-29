package ca.feedline.service;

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
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Service
@ConditionalOnProperty(name = "feed.cluster-bank.enabled", havingValue = "true", matchIfMissing = true)
@SuppressFBWarnings(value = {"EI_EXPOSE_REP2", "REC_CATCH_EXCEPTION"},
        justification = "injected Spring collaborators are stored as-is; the scheduled snapshot deliberately never throws")
public class ClusterBankService {

    private static final Logger log = LoggerFactory.getLogger(ClusterBankService.class);

    private final StoryClusterRepository clusters;
    private final StoryClusterMemberRepository members;
    private final ItemRepository items;
    private final ClusterBankVersionRepository bank;
    private final SourceCategoryService categories;
    private final FeedProperties feedProperties;
    private final Clock clock;
    private final ImportanceScoreService importanceScore;
    private final ObjectMapper objectMapper;

    public ClusterBankService() {
        this(null, null, null, null, new SourceCategoryService(), new FeedProperties(), Clock.systemUTC(), null);
    }

    public ClusterBankService(Clock clock) {
        this(null, null, null, null, new SourceCategoryService(), new FeedProperties(),
                clock == null ? Clock.systemUTC() : clock, null);
    }

    public ClusterBankService(FeedProperties feedProperties) {
        this(null, null, null, null, new SourceCategoryService(),
                feedProperties == null ? new FeedProperties() : feedProperties, Clock.systemUTC(), null);
    }

    public ClusterBankService(FeedProperties feedProperties, Clock clock) {
        this(null, null, null, null, new SourceCategoryService(),
                feedProperties == null ? new FeedProperties() : feedProperties,
                clock == null ? Clock.systemUTC() : clock, null);
    }

    public ClusterBankService(StoryClusterRepository clusters,
                              StoryClusterMemberRepository members,
                              ItemRepository items,
                              ClusterBankVersionRepository bank,
                              SourceCategoryService categories,
                              FeedProperties feedProperties,
                              Clock clock) {
        this(clusters, members, items, bank, categories, feedProperties, clock, null);
    }

    @Autowired
    public ClusterBankService(StoryClusterRepository clusters,
                              StoryClusterMemberRepository members,
                              ItemRepository items,
                              ClusterBankVersionRepository bank,
                              SourceCategoryService categories,
                              FeedProperties feedProperties,
                              Clock clock,
                              ImportanceScoreService importanceScore) {
        this.clusters = clusters;
        this.members = members;
        this.items = items;
        this.bank = bank;
        this.categories = categories == null ? new SourceCategoryService() : categories;
        this.feedProperties = feedProperties == null ? new FeedProperties() : feedProperties;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.importanceScore = importanceScore;
        this.objectMapper = new ObjectMapper();
    }

    @Scheduled(fixedDelayString = "${feed.cluster-bank.interval-ms:300000}")
    @Transactional
    public void scheduledSnapshot() {
        log.info("Cluster bank snapshot started");
        long startedAt = System.nanoTime();
        int inserted;
        try {
            inserted = snapshot();
        } catch (Exception e) {
            log.error("Cluster bank snapshot failed", e);
            inserted = 0;
        }
        log.info("Cluster bank snapshot completed in {} ms; rows inserted: {}",
                Duration.ofNanos(System.nanoTime() - startedAt).toMillis(), inserted);
    }

    @Transactional
    public int snapshot() {
        if (clusters == null || members == null || items == null || bank == null) {
            return 0;
        }
        Instant now = clock.instant();
        Map<String, List<String>> tagsByUrl = tagsByUrl();
        int inserted = 0;
        List<StoryCluster> allClusters = new ArrayList<>(clusters.findAll());
        for (StoryCluster c : allClusters) {
            try {
                inserted += bankCluster(now, tagsByUrl, c);
            } catch (JsonProcessingException e) {
                log.error("Cluster bank snapshot: JSON failure for cluster {}, skipping", c.getId(), e);
            }
        }
        for (Long id : bank.findBankedClusterIds()) {
            try {
                if (clusters.findById(id).isPresent()) {
                    continue;
                }
                Optional<ClusterBankVersion> latest = bank.findTopByClusterIdOrderByBankedAtDesc(id);
                if (latest.isEmpty() || latest.get().isVanished()) {
                    continue;
                }
                ClusterBankVersion row = new ClusterBankVersion();
                ClusterBankVersion src = latest.get();
                row.setClusterId(src.getClusterId());
                row.setRepresentativeItemId(src.getRepresentativeItemId());
                row.setRepresentativeTitle(src.getRepresentativeTitle());
                row.setClusterCreatedAt(src.getClusterCreatedAt());
                row.setFirstSeenAt(src.getFirstSeenAt());
                row.setLastSeenAt(src.getLastSeenAt());
                row.setMemberCount(src.getMemberCount());
                row.setStateHash(src.getStateHash());
                row.setBankedAt(now);
                row.setVanished(true);
                row.setPayload(appendVanished(src.getPayload()));
                bank.save(row);
                inserted++;
            } catch (JsonProcessingException e) {
                log.error("Cluster bank snapshot: JSON failure for vanished cluster {}, skipping", id, e);
            }
        }
        log.info("Cluster bank snapshot inserted {} rows", inserted);
        return inserted;
    }

    private Map<String, List<String>> tagsByUrl() {
        Map<String, List<String>> tagsByUrl = new HashMap<>();
        if (feedProperties == null || feedProperties.getSources() == null) {
            return tagsByUrl;
        }
        for (FeedProperties.Source source : feedProperties.getSources()) {
            String url = source.getUrl();
            if (url == null || url.isBlank()) {
                continue;
            }
            List<String> tags = source.getTags();
            if (tags == null || tags.isEmpty()) {
                continue;
            }
            List<String> cleaned = new ArrayList<>();
            for (String tag : tags) {
                if (tag != null) {
                    cleaned.add(tag);
                }
            }
            if (!cleaned.isEmpty()) {
                tagsByUrl.put(url, cleaned);
            }
        }
        return tagsByUrl;
    }

    private int bankCluster(Instant now, Map<String, List<String>> tagsByUrl, StoryCluster c)
            throws JsonProcessingException {
        List<StoryClusterMember> msRaw = members.findByClusterId(c.getId());
        List<StoryClusterMember> ms = new ArrayList<>(msRaw == null ? List.of() : msRaw);
        ms.sort(Comparator.comparingLong(StoryClusterMember::getItemId));
        List<Long> itemIds = ms.stream().map(StoryClusterMember::getItemId).toList();
        Map<Long, Item> itemById = itemsByIds(itemIds);
        int baseScore = 0;
        if (importanceScore != null) {
            baseScore = importanceScore.baseScore(memberSignals(ms, itemById));
            if (baseScore != c.getImportanceScore()
                    || c.getImportanceVersion() != ImportanceScoreService.VERSION) {
                c.setImportanceScore(baseScore);
                c.setImportanceVersion(ImportanceScoreService.VERSION);
                clusters.save(c);
            }
        }
        String canonical = c.getId() + "|" + c.getRepresentativeItemId() + "|" + c.getFirstSeenAt() + "|"
                + c.getLastSeenAt() + "|" + ms.size() + "|"
                + itemIds.stream().map(String::valueOf).collect(Collectors.joining(","))
                + "|"
                + ms.stream().map(m -> m.getItemId() + ":" + instrumentsCsvOf(itemById.get(m.getItemId())))
                        .collect(Collectors.joining(";"))
                + "|"
                + ms.stream().map(m -> m.getItemId() + ":" + eventTypeOf(itemById.get(m.getItemId())))
                        .collect(Collectors.joining(";"))
                + "|" + baseScore;
        String hash = sha256(canonical);
        Optional<ClusterBankVersion> latest = bank.findTopByClusterIdOrderByBankedAtDesc(c.getId());
        if (latest.isPresent() && hash.equals(latest.get().getStateHash()) && !latest.get().isVanished()) {
            return 0;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        String representativeTitle = representativeTitle(c);
        payload.put("clusterId", c.getId());
        payload.put("representativeItemId", c.getRepresentativeItemId());
        payload.put("representativeTitle", representativeTitle);
        payload.put("createdAt", iso(c.getCreatedAt()));
        payload.put("firstSeenAt", iso(c.getFirstSeenAt()));
        payload.put("lastSeenAt", iso(c.getLastSeenAt()));
        payload.put("sources", sortedSourceNames(ms, itemById));
        payload.put("categories", sortedCategories(ms, itemById));
        payload.put("instruments", sortedInstruments(ms, itemById));
        payload.put("eventTypes", sortedEventTypes(ms, itemById));
        payload.put("importanceScore", baseScore);
        payload.put("members", memberMaps(ms, tagsByUrl, itemById));
        String json = objectMapper.writeValueAsString(payload);
        ClusterBankVersion row = new ClusterBankVersion();
        row.setClusterId(c.getId());
        row.setBankedAt(now);
        row.setRepresentativeItemId(c.getRepresentativeItemId());
        row.setRepresentativeTitle(representativeTitle);
        row.setClusterCreatedAt(c.getCreatedAt());
        row.setFirstSeenAt(c.getFirstSeenAt());
        row.setLastSeenAt(c.getLastSeenAt());
        row.setMemberCount(ms.size());
        row.setStateHash(hash);
        row.setVanished(false);
        row.setPayload(json);
        bank.save(row);
        return 1;
    }

    /**
     * Batch-load items by id into a map so the cluster bank performs one
     * {@code items.findAllById} query per cluster instead of one findById per
     * member (N+1).
     */
    private Map<Long, Item> itemsByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, Item> byId = new HashMap<>();
        for (Item it : items.findAllById(ids)) {
            byId.put(it.getId(), it);
        }
        return byId;
    }

    private List<ImportanceScoreService.MemberSignal> memberSignals(List<StoryClusterMember> ms,
                                                                    Map<Long, Item> itemById) {
        List<ImportanceScoreService.MemberSignal> out = new ArrayList<>();
        for (StoryClusterMember m : ms) {
            Item it = itemById.get(m.getItemId());
            String sourceName = it == null || it.getSource() == null ? null : it.getSource().getName();
            String wire = it == null ? null : StoryClusterService.wireCredit(it.getSummary());
            out.add(new ImportanceScoreService.MemberSignal(
                    sourceName, wire, eventTypeOf(it), instrumentsListOf(it)));
        }
        return out;
    }

    private String representativeTitle(StoryCluster c) {
        if (c.getRepresentativeItemId() == null || items == null) {
            return null;
        }
        return items.findById(c.getRepresentativeItemId()).map(Item::getTitle).orElse(null);
    }

    static List<String> instrumentsListOf(Item item) {
        if (item == null) {
            return List.of();
        }
        return parseInstrumentsCsv(item.getExtractedInstruments());
    }

    static String eventTypeOf(Item item) {
        if (item == null || item.getEventType() == null) {
            return "";
        }
        return item.getEventType();
    }

    static List<String> parseInstrumentsCsv(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String part : csv.split(",")) {
            String v = part == null ? "" : part.trim();
            if (!v.isEmpty()) {
                out.add(v);
            }
        }
        if (out.isEmpty()) {
            return List.of();
        }
        return List.copyOf(out);
    }

    private static String instrumentsCsvOf(Item item) {
        if (item == null || item.getExtractedInstruments() == null) {
            return "";
        }
        return item.getExtractedInstruments();
    }

    private List<String> sortedSourceNames(List<StoryClusterMember> ms, Map<Long, Item> itemById) {
        TreeSet<String> names = new TreeSet<>();
        for (StoryClusterMember m : ms) {
            Item it = itemById.get(m.getItemId());
            if (it != null && it.getSource() != null && it.getSource().getName() != null) {
                names.add(it.getSource().getName());
            }
        }
        return new ArrayList<>(names);
    }

    private List<String> sortedCategories(List<StoryClusterMember> ms, Map<Long, Item> itemById) {
        TreeSet<String> cats = new TreeSet<>();
        for (StoryClusterMember m : ms) {
            Item it = itemById.get(m.getItemId());
            String sourceName = it == null || it.getSource() == null ? null : it.getSource().getName();
            if (sourceName != null) {
                String category = categories.categoryForSourceName(sourceName);
                if (category != null) {
                    cats.add(category);
                }
            }
        }
        return new ArrayList<>(cats);
    }

    private List<String> sortedInstruments(List<StoryClusterMember> ms, Map<Long, Item> itemById) {
        TreeSet<String> out = new TreeSet<>();
        for (StoryClusterMember m : ms) {
            Item it = itemById.get(m.getItemId());
            out.addAll(instrumentsListOf(it));
        }
        return new ArrayList<>(out);
    }

    private List<String> sortedEventTypes(List<StoryClusterMember> ms, Map<Long, Item> itemById) {
        TreeSet<String> out = new TreeSet<>();
        for (StoryClusterMember m : ms) {
            Item it = itemById.get(m.getItemId());
            String et = eventTypeOf(it);
            if (et != null && !et.isEmpty()) {
                out.add(et);
            }
        }
        return new ArrayList<>(out);
    }

    private List<Map<String, Object>> memberMaps(List<StoryClusterMember> ms,
                                                 Map<String, List<String>> tagsByUrl,
                                                 Map<Long, Item> itemById) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (StoryClusterMember m : ms) {
            Item it = itemById.get(m.getItemId());
            FeedSource source = it == null ? null : it.getSource();
            String sourceName = source == null ? null : source.getName();
            Map<String, Object> mm = new LinkedHashMap<>();
            mm.put("itemId", m.getItemId());
            mm.put("sourceId", source == null ? null : source.getId());
            mm.put("sourceName", sourceName);
            mm.put("category", sourceName == null ? null : categories.categoryForSourceName(sourceName));
            String url = source == null ? null : source.getUrl();
            mm.put("tags", url == null ? List.of() : tagsByUrl.getOrDefault(url, List.of()));
            mm.put("instruments", instrumentsListOf(it));
            mm.put("eventType", eventTypeOf(it));
            mm.put("publishedAt", iso(it == null ? null : it.getPublishedAt()));
            mm.put("fetchedAt", iso(it == null ? null : it.getFetchedAt()));
            mm.put("matchedRule", m.getMatchedRule());
            mm.put("similarity", m.getSimilarity());
            mm.put("joinedAt", iso(m.getJoinedAt()));
            out.add(mm);
        }
        return out;
    }

    private String iso(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    private static String sha256(String input) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private String appendVanished(String payload) throws JsonProcessingException {
        @SuppressWarnings("unchecked")
        Map<String, Object> map = objectMapper.readValue(payload, new TypeReference<LinkedHashMap<String, Object>>() {
        });
        map.put("vanished", true);
        return objectMapper.writeValueAsString(map);
    }
}
