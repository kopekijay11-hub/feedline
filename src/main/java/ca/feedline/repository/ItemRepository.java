package ca.feedline.repository;

import ca.feedline.domain.Item;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Repository for the {@code items} table.
 *
 * <p>The unique constraint on {@code (source_id, guid)} is the single source of
 * truth for "insert-if-absent" feed item semantics.
 */
public interface ItemRepository extends JpaRepository<Item, Long> {

    List<Item> findBySourceIdOrderByFetchedAtDesc(Long sourceId);

    long countBySourceIdAndGuid(Long sourceId, String guid);

    Optional<Item> findBySourceIdAndGuid(Long sourceId, String guid);

    Optional<Item> findByGuid(String guid);

    List<Item> findByFetchedAtGreaterThanEqual(Instant cutoff);

    @Query("SELECT i FROM Item i WHERE i.source.id IN :sourceIds ORDER BY COALESCE(i.publishedAt, i.fetchedAt) DESC, i.id DESC")
    List<Item> findNewestBySourceIds(@Param("sourceIds") List<Long> sourceIds, Pageable pageable);

    @Modifying
    @Transactional
    @Query(value = """
            DELETE FROM items
            WHERE id IN (
                SELECT id FROM items
                WHERE fetched_at < :cutoff
                ORDER BY fetched_at, id
                LIMIT :batchSize
            )
            """, nativeQuery = true)
    int deleteFetchedBefore(@Param("cutoff") Instant cutoff, @Param("batchSize") int batchSize);

    List<Item> findFirst500ByExtractionVersionOrderByIdAsc(int version);

    List<Item> findFirst500ByEventTypeVersionOrderByIdAsc(int version);

    /**
     * Per-source publish-to-first-seen lag aggregate over items fetched at or
     * after {@code cutoff}.
     *
     * <p>Lag is {@code fetched_at - published_at} in seconds. Rows with a null
     * {@code published_at} are counted by {@code itemCount} and
     * {@code nullPublishedCount}. Negative lags (published after fetched) are
     * counted by {@code negativeLagCount} and excluded from the median, p90 and
     * max aggregates. Ordered by median lag descending, sources without a
     * measurable lag last, then by name.
     */
    @Query(value = """
            SELECT s.name AS "sourceName",
                   count(*) AS "itemCount",
                   count(*) FILTER (WHERE i.published_at IS NULL) AS "nullPublishedCount",
                   count(*) FILTER (WHERE i.published_at IS NOT NULL AND i.fetched_at < i.published_at) AS "negativeLagCount",
                   round(percentile_cont(0.5) WITHIN GROUP (
                       ORDER BY CASE WHEN i.fetched_at >= i.published_at
                                     THEN extract(epoch FROM i.fetched_at - i.published_at) END)::numeric)::bigint AS "medianLagSeconds",
                   round(percentile_cont(0.9) WITHIN GROUP (
                       ORDER BY CASE WHEN i.fetched_at >= i.published_at
                                     THEN extract(epoch FROM i.fetched_at - i.published_at) END)::numeric)::bigint AS "p90LagSeconds",
                   round(max(CASE WHEN i.fetched_at >= i.published_at
                                  THEN extract(epoch FROM i.fetched_at - i.published_at) END)::numeric)::bigint AS "maxLagSeconds"
            FROM items i
            JOIN feed_sources s ON s.id = i.source_id
            WHERE i.fetched_at >= :cutoff
            GROUP BY s.id, s.name
            ORDER BY "medianLagSeconds" DESC NULLS LAST, s.name
            """, nativeQuery = true)
    List<SourceLagAggregate> findSourceLagStats(@Param("cutoff") Instant cutoff);
}
