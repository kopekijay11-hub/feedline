package ca.feedline.service;

import ca.feedline.config.FeedProperties;
import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.dto.ItemDto;
import ca.feedline.repository.StoryClusterMemberRepository;
import ca.feedline.domain.StoryClusterMember;
import ca.feedline.dto.ItemsPage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@Transactional(readOnly = true)
public class ItemQueryService {

    private final EntityManager entityManager;
    private final FeedProperties.Items itemsConfig;
    private StoryClusterMemberRepository clusterMemberRepository;
    private SearchExpansionService searchExpansionService;
    private SourceCategoryService sourceCategoryService;

    @Autowired
    public void setSourceCategoryService(SourceCategoryService sourceCategoryService) {
        this.sourceCategoryService = sourceCategoryService;
    }

    private SourceCategoryService categories() {
        if (sourceCategoryService == null) {
            sourceCategoryService = SourceCategoryService.loaded();
        }
        return sourceCategoryService;
    }

    ItemQueryService(EntityManager entityManager) {
        this(entityManager, new FeedProperties().getItems(), null);
    }

    @Autowired
    public ItemQueryService(EntityManager entityManager, FeedProperties feedProperties) {
        this(entityManager, feedProperties == null ? new FeedProperties().getItems() : feedProperties.getItems(), null);
    }

    @Autowired
    public void setStoryClusterMemberRepository(StoryClusterMemberRepository clusterMemberRepository) {
        this.clusterMemberRepository = clusterMemberRepository;
    }

    @Autowired
    public void setSearchExpansionService(SearchExpansionService searchExpansionService) {
        this.searchExpansionService = searchExpansionService;
    }

    ItemQueryService(EntityManager entityManager, FeedProperties.Items itemsConfig) {
        this(entityManager, itemsConfig, null);
    }

    ItemQueryService(EntityManager entityManager, FeedProperties.Items itemsConfig, StoryClusterMemberRepository clusterMemberRepository) {
        this.entityManager = entityManager;
        this.itemsConfig = itemsConfig == null ? new FeedProperties().getItems() : itemsConfig;
        this.clusterMemberRepository = clusterMemberRepository;
    }

    public ItemsPage list(Long source, String q, Instant from, Instant to, Instant fetchedFrom,
                          Instant fetchedTo, String cursor, int requestedSize) {
        return list(source, (java.util.List<Long>) null, q, from, to, fetchedFrom, fetchedTo, cursor, requestedSize);
    }

    public ItemsPage list(Long source, java.util.List<Long> sources, String q, Instant from, Instant to,
                          Instant fetchedFrom, Instant fetchedTo, String cursor, int requestedSize) {
        return listInternal(source, sources, q, from, to, fetchedFrom, fetchedTo, cursor, requestedSize, null);
    }

    public ItemsPage list(Long source, String sources, String q, Instant from, Instant to, Instant fetchedFrom,
                          Instant fetchedTo, String cursor, int requestedSize) {
        java.util.List<Long> parsed = parseSources(sources);
        return list(source, parsed, q, from, to, fetchedFrom, fetchedTo, cursor, requestedSize);
    }

    public ItemsPage list(Long source, String q, Instant from, Instant to, Instant fetchedFrom,
                          Instant fetchedTo, String cursor, int requestedSize, String sort) {
        return list(source, (java.util.List<Long>) null, q, from, to, fetchedFrom, fetchedTo, cursor, requestedSize, sort);
    }

    public ItemsPage list(Long source, java.util.List<Long> sources, String q, Instant from, Instant to,
                          Instant fetchedFrom, Instant fetchedTo, String cursor, int requestedSize, String sort) {
        return listInternal(source, sources, q, from, to, fetchedFrom, fetchedTo, cursor, requestedSize, sort);
    }

    public ItemsPage list(Long source, String sources, String q, Instant from, Instant to, Instant fetchedFrom,
                          Instant fetchedTo, String cursor, int requestedSize, String sort) {
        java.util.List<Long> parsed = parseSources(sources);
        return list(source, parsed, q, from, to, fetchedFrom, fetchedTo, cursor, requestedSize, sort);
    }

    public ItemsPage list(Long source, java.util.List<Long> sources, String q, String sort, Instant from, Instant to,
                          Instant fetchedFrom, Instant fetchedTo, String cursor, int requestedSize) {
        return listInternal(source, sources, q, from, to, fetchedFrom, fetchedTo, cursor, requestedSize, sort);
    }

    /**
     * Additive category filter. When {@code category} is non-blank it is applied
     * as a source-category filter (source ids resolved from categories.json).
     * It cannot be combined with {@code source}/{@code sources}; existing callers
     * that omit {@code category} keep the previous behaviour exactly.
     */
    public ItemsPage list(Long source, java.util.List<Long> sources, String q, Instant from, Instant to,
                          Instant fetchedFrom, Instant fetchedTo, String cursor, int requestedSize, String sort,
                          String category) {
        return listInternal(source, sources, q, from, to, fetchedFrom, fetchedTo, cursor, requestedSize, sort, category);
    }

    public ItemsPage list(Long source, String sources, String q, String sort, Instant from, Instant to, Instant fetchedFrom,
                          Instant fetchedTo, String cursor, int requestedSize) {
        java.util.List<Long> parsed = parseSources(sources);
        return list(source, parsed, q, from, to, fetchedFrom, fetchedTo, cursor, requestedSize, sort);
    }

    private ItemsPage listInternal(Long source, java.util.List<Long> sources, String q, Instant from, Instant to,
                                   Instant fetchedFrom, Instant fetchedTo, String cursor, int requestedSize, String sort) {
        return listInternal(source, sources, q, from, to, fetchedFrom, fetchedTo, cursor, requestedSize, sort, null);
    }

    private ItemsPage listInternal(Long source, java.util.List<Long> sources, String q, Instant from, Instant to,
                                   Instant fetchedFrom, Instant fetchedTo, String cursor, int requestedSize, String sort,
                                   String category) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("from must not be after to");
        }
        if (fetchedFrom != null && fetchedTo != null && fetchedFrom.isAfter(fetchedTo)) {
            throw new IllegalArgumentException("fetchedFrom must not be after fetchedTo");
        }
        java.util.List<Long> effective = new java.util.ArrayList<>();
        boolean hasSource = source != null;
        boolean hasSources = sources != null && !sources.isEmpty();
        if (hasSource && hasSources) {
            throw new IllegalArgumentException("source and sources are mutually exclusive");
        }
        if (hasSource) {
            effective.add(source);
        }
        if (hasSources) {
            for (Long s : sources) {
                if (s != null) {
                    effective.add(s);
                }
            }
        }
        java.util.List<Long> categorySources = null;
        if (category != null && !category.isBlank()) {
            if (hasSource || hasSources) {
                throw new IllegalArgumentException("category cannot be combined with source or sources");
            }
            categorySources = entityManager.createQuery("SELECT s FROM FeedSource s", FeedSource.class)
                    .getResultList().stream()
                    .filter(s -> category.equals(categories().categoryForSourceName(s.getName())))
                    .map(FeedSource::getId)
                    .toList();
            if (categorySources.isEmpty()) {
                return new ItemsPage(List.of(), null, 0, false);
            }
            effective.addAll(categorySources);
        }
        if (effective.size() > 50) {
            throw new IllegalArgumentException("too many source ids (max 50)");
        }
        SortMode sortMode = parseSortMode(sort);
        int size = requestedSize <= 0 ? itemsConfig.getDefaultPageSize() : Math.min(requestedSize, itemsConfig.getMaxPageSize());
        Cursor c = decodeCursor(cursor, sortMode);

        StringBuilder where = new StringBuilder("WHERE 1=1");
        if (!effective.isEmpty()) {
            where.append(" AND source_id IN (:sources)");
        }
        String qTsq = null;
        if (q != null && !q.isBlank()) {
            qTsq = SearchQueryBuilder.build(q,
                    searchExpansionService == null ? Map.of() : searchExpansionService.expansions());
            if (qTsq != null) {
                where.append(" AND (search_vector @@ to_tsquery(CAST(:searchLanguage AS regconfig), :qTsq)")
                        .append(" OR search_vector @@ plainto_tsquery(CAST(:searchLanguage AS regconfig), :q)")
                        .append(" OR source_id IN (SELECT id FROM feed_sources WHERE name ILIKE :qLike))");
            } else {
                where.append(" AND search_vector @@ plainto_tsquery(CAST(:searchLanguage AS regconfig), :q)");
            }
        }
        if (from != null) {
            where.append(" AND published_at >= :from");
        }
        if (to != null) {
            where.append(" AND published_at <= :to");
        }
        if (fetchedFrom != null) {
            where.append(" AND fetched_at >= :fetchedFrom");
        }
        if (fetchedTo != null) {
            where.append(" AND fetched_at <= :fetchedTo");
        }
        // null policy: a date range excludes rows with null published_at automatically,
        // because the comparisons above are UNKNOWN for null. No extra predicate needed.

        // total count (filters only, no cursor)
        String countSql = "SELECT COUNT(*) FROM items " + where;
        Query countQuery = entityManager.createNativeQuery(countSql);
        bindParams(countQuery, effective, q, from, to, fetchedFrom, fetchedTo, null, qTsq);
        long total = ((Number) countQuery.getSingleResult()).longValue();

        // page query
        StringBuilder pageSql;
        if (sortMode == SortMode.TOP) {
            pageSql = new StringBuilder(
                    "SELECT i.id, i.source_id, i.guid, i.link, i.title, i.summary, i.published_at, i.fetched_at, scm.cluster_id, COALESCE(cs.cnt, 1) "
                            + "FROM items i LEFT JOIN story_cluster_members scm ON scm.item_id = i.id "
                            + "LEFT JOIN (SELECT cluster_id, COUNT(*) AS cnt FROM story_cluster_members GROUP BY cluster_id) cs "
                            + "ON cs.cluster_id = scm.cluster_id "
                            + qualifyPageWhere(where));
            if (c != null) {
                pageSql.append(" AND (COALESCE(cs.cnt, 1) < :cs OR (COALESCE(cs.cnt, 1) = :cs AND i.fetched_at < :cf) OR (COALESCE(cs.cnt, 1) = :cs AND i.fetched_at = :cf AND i.id < :ci))");
            }
            pageSql.append(" ORDER BY COALESCE(cs.cnt, 1) DESC, i.fetched_at DESC, i.id DESC LIMIT :limit");
        } else if (sortMode == SortMode.PUBLISHED) {
            pageSql = new StringBuilder(
                    "SELECT i.id, i.source_id, i.guid, i.link, i.title, i.summary, i.published_at, i.fetched_at, scm.cluster_id "
                            + "FROM items i LEFT JOIN story_cluster_members scm ON scm.item_id = i.id "
                            + qualifyPageWhere(where));
            if (c != null) {
                if (c.publishedAt() != null) {
                    pageSql.append(" AND (i.published_at < :cp OR (i.published_at = :cp AND (i.fetched_at < :cf OR (i.fetched_at = :cf AND i.id < :ci))) OR i.published_at IS NULL)");
                } else {
                    pageSql.append(" AND (i.published_at IS NULL AND (i.fetched_at < :cf OR (i.fetched_at = :cf AND i.id < :ci)))");
                }
            }
            pageSql.append(" ORDER BY i.published_at DESC NULLS LAST, i.fetched_at DESC, i.id DESC LIMIT :limit");
        } else {
            pageSql = new StringBuilder(
                    "SELECT i.id, i.source_id, i.guid, i.link, i.title, i.summary, i.published_at, i.fetched_at, scm.cluster_id "
                            + "FROM items i LEFT JOIN story_cluster_members scm ON scm.item_id = i.id "
                            + qualifyPageWhere(where));
            if (c != null) {
                pageSql.append(" AND (i.fetched_at < :cf OR (i.fetched_at = :cf AND i.id < :ci))");
            }
            pageSql.append(" ORDER BY i.fetched_at DESC, i.id DESC LIMIT :limit");
        }
        Query pageQuery = entityManager.createNativeQuery(pageSql.toString());
        bindParams(pageQuery, effective, q, from, to, fetchedFrom, fetchedTo, c, qTsq);
        if (c != null) {
            if (sortMode == SortMode.TOP && c.effectiveSize() != null) {
                pageQuery.setParameter("cs", c.effectiveSize());
            }
            if (sortMode == SortMode.PUBLISHED && c.publishedAt() != null) {
                pageQuery.setParameter("cp", c.publishedAt());
            }
            pageQuery.setParameter("cf", c.fetchedAt());
            pageQuery.setParameter("ci", c.id());
        }
        pageQuery.setParameter("limit", size + 1);

        @SuppressWarnings("unchecked")
        List<Object[]> rows = pageQuery.getResultList();
        boolean hasMore = rows.size() > size;
        if (hasMore) {
            rows = new ArrayList<>(rows.subList(0, size));
        }
        List<ItemDto> items = new ArrayList<>();
        for (Object[] r : rows) {
            items.add(new ItemDto(
                    ((Number) r[0]).longValue(),
                    ((Number) r[1]).longValue(),
                    (String) r[2],
                    (String) r[3],
                    (String) r[4],
                    (String) r[5],
                    toInstant(r[6]),
                    toInstant(r[7]),
                    r[8] == null ? null : ((Number) r[8]).longValue(),
                    null
            ));
        }
        items = attachClusterSizes(items);
        String nextCursor = null;
        if (hasMore && !items.isEmpty()) {
            ItemDto last = items.get(items.size() - 1);
            if (sortMode == SortMode.TOP) {
                int eff = (last.clusterSize() == null) ? 1 : last.clusterSize();
                nextCursor = encodeCursor(eff, last.fetchedAt(), last.id());
            } else if (sortMode == SortMode.PUBLISHED) {
                nextCursor = encodePublishedCursor(last.publishedAt(), last.fetchedAt(), last.id());
            } else {
                nextCursor = encodeCursor(last.fetchedAt(), last.id());
            }
        }
        return new ItemsPage(items, nextCursor, total, hasMore);
    }

    // clusterSize is the member count of the item's cluster, from the same
    // story_cluster_members rows the clusterId join uses. Null when unclustered.
    private List<ItemDto> attachClusterSizes(List<ItemDto> page) {
        List<Long> clusterIds = page.stream()
                .map(ItemDto::clusterId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, Integer> sizes = new HashMap<>();
        if (!clusterIds.isEmpty()) {
            for (Object[] row : clusterMemberRepository.clusterSizesByIds(clusterIds)) {
                sizes.put(((Number) row[0]).longValue(), ((Number) row[1]).intValue());
            }
        }
        List<ItemDto> sized = new ArrayList<>(page.size());
        for (ItemDto it : page) {
            Integer size = null;
            if (it.clusterId() != null) {
                size = sizes.getOrDefault(it.clusterId(), 0);
            }
            sized.add(new ItemDto(it.id(), it.sourceId(), it.guid(), it.link(), it.title(), it.summary(),
                    it.publishedAt(), it.fetchedAt(), it.clusterId(), size));
        }
        return sized;
    }

    public ItemDto findById(Long id) {
        Item item = entityManager.find(Item.class, id);
        if (item == null) {
            return null;
        }
        Long clusterId = null;
        Integer clusterSize = null;
        if (clusterMemberRepository != null) {
            clusterId = clusterMemberRepository.findByItemId(item.getId())
                    .map(StoryClusterMember::getClusterId).orElse(null);
            if (clusterId != null) {
                clusterSize = clusterMemberRepository.countByClusterId(clusterId);
            }
        }
        return new ItemDto(
                item.getId(),
                item.getSource().getId(),
                item.getGuid(),
                item.getLink(),
                item.getTitle(),
                item.getSummary(),
                item.getPublishedAt(),
                item.getFetchedAt(),
                clusterId,
                clusterSize
        );
    }

    /**
     * Qualify the four item columns for the page query (which aliases {@code items} as
     * {@code i}). The count query runs against an unaliased {@code items} and keeps the
     * unqualified column names. Extracted here so the qualification happens in one place
     * instead of two inline replace chains.
     */
    private static String qualifyPageWhere(StringBuilder where) {
        return where.toString()
                .replace("source_id", "i.source_id")
                .replace("search_vector", "i.search_vector")
                .replace("published_at", "i.published_at")
                .replace("fetched_at", "i.fetched_at");
    }

    /**
     * Parse a comma-separated source id list into {@link Long}s, or {@code null} when
     * blank. Invalid ids surface as {@link IllegalArgumentException}. Consolidates the
     * previously duplicated CSV parsing across the {@code list(String sources)} overloads.
     */
    private static java.util.List<Long> parseSources(String sources) {
        if (sources == null || sources.isBlank()) {
            return null;
        }
        java.util.List<Long> parsed = new java.util.ArrayList<>();
        for (String part : sources.split(",")) {
            String t = part.trim();
            if (t.isEmpty()) {
                continue;
            }
            try {
                parsed.add(Long.valueOf(t));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("invalid source id: " + t);
            }
        }
        if (parsed.isEmpty()) {
            return null;
        }
        return parsed;
    }

    private void bindParams(Query q, java.util.List<Long> sources, String text, Instant from, Instant to,
                            Instant fetchedFrom, Instant fetchedTo, Cursor cursor, String qTsq) {
        if (sources != null && !sources.isEmpty()) {
            q.setParameter("sources", sources);
        }
        if (text != null && !text.isBlank()) {
            q.setParameter("q", text);
            q.setParameter("searchLanguage", itemsConfig.getSearchLanguage());
            if (qTsq != null) {
                q.setParameter("qTsq", qTsq);
                q.setParameter("qLike", "%" + text.trim().replace("%", "").replace("_", "") + "%");
            }
        }
        if (from != null) {
            q.setParameter("from", java.sql.Timestamp.from(from));
        }
        if (to != null) {
            q.setParameter("to", java.sql.Timestamp.from(to));
        }
        if (fetchedFrom != null) {
            q.setParameter("fetchedFrom", java.sql.Timestamp.from(fetchedFrom));
        }
        if (fetchedTo != null) {
            q.setParameter("fetchedTo", java.sql.Timestamp.from(fetchedTo));
        }
    }

    private Instant toInstant(Object o) {
        if (o == null) {
            return null;
        }
        if (o instanceof Instant i) {
            return i;
        }
        if (o instanceof java.sql.Timestamp ts) {
            return ts.toInstant();
        }
        if (o instanceof java.time.OffsetDateTime odt) {
            return odt.toInstant();
        }
        return Instant.parse(o.toString());
    }

    private static SortMode parseSortMode(String sort) {
        if (sort == null || sort.equals("recent")) {
            return SortMode.RECENT;
        }
        if (sort.equals("top")) {
            return SortMode.TOP;
        }
        if (sort.equals("published")) {
            return SortMode.PUBLISHED;
        }
        throw new IllegalArgumentException("invalid sort value: " + sort);
    }

    private Cursor decodeCursor(String cursor, SortMode sortMode) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(cursor), java.nio.charset.StandardCharsets.UTF_8);
            String[] parts = decoded.split("\\|", -1);
            if (sortMode == SortMode.TOP) {
                if (parts.length != 3) {
                    throw new IllegalArgumentException("bad cursor");
                }
                int eff = Integer.parseInt(parts[0]);
                Instant ts = Instant.parse(parts[1]);
                long id = Long.parseLong(parts[2]);
                return new Cursor(ts, id, eff, null);
            }
            if (sortMode == SortMode.PUBLISHED) {
                if (parts.length != 4 || !"pub".equals(parts[0])) {
                    throw new IllegalArgumentException("bad cursor");
                }
                Instant pub = parts[1].isEmpty() ? null : Instant.parse(parts[1]);
                Instant fetched = Instant.parse(parts[2]);
                long id = Long.parseLong(parts[3]);
                return new Cursor(fetched, id, null, pub);
            }
            if (parts.length != 2) {
                throw new IllegalArgumentException("bad cursor");
            }
            Instant ts = Instant.parse(parts[0]);
            long id = Long.parseLong(parts[1]);
            return new Cursor(ts, id, null, null);
        } catch (IllegalArgumentException | DateTimeException e) {
            throw new IllegalArgumentException("malformed cursor");
        }
    }

    private String encodeCursor(int effectiveSize, Instant fetchedAt, Long id) {
        String raw = effectiveSize + "|" + fetchedAt.toString() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private String encodeCursor(Instant fetchedAt, Long id) {
        String raw = fetchedAt.toString() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private String encodePublishedCursor(Instant publishedAt, Instant fetchedAt, Long id) {
        String pub = publishedAt == null ? "" : publishedAt.toString();
        String raw = "pub|" + pub + "|" + fetchedAt.toString() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private enum SortMode {
        RECENT, TOP, PUBLISHED
    }

    private record Cursor(Instant fetchedAt, long id, Integer effectiveSize, Instant publishedAt) {
    }
}
