package ca.feedline.repository;

import ca.feedline.domain.FeedSource;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Repository for the feed registry. The {@link #findByUrl(String)} query is the
 * insert-if-absent lookup used by the poller when a feed row is missing.
 */
public interface FeedSourceRepository extends JpaRepository<FeedSource, Long> {

    Optional<FeedSource> findByUrl(String url);

    Optional<FeedSource> findByName(String name);

    @Query("SELECT s.id, s.name FROM FeedSource s WHERE s.id IN :ids")
    List<Object[]> findSourceNamesByIdIn(@Param("ids") Collection<Long> ids);

    /**
     * Inserts a new feed source if the URL does not already exist.
     * Uses PostgreSQL {@code ON CONFLICT (url) DO NOTHING} to avoid
     * unique constraint violations (SQLState 23505) when multiple threads
     * attempt to seed the same source concurrently during cold boot.
     *
     * @param name the feed source name
     * @param url the feed source URL (unique)
     * @param enabled whether the source is enabled
     * @return 1 if a new row was inserted, 0 if a row with the same URL already existed
     */
    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO feed_sources (name, url, enabled)
            VALUES (:name, :url, :enabled)
            ON CONFLICT (url) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("name") String name,
                       @Param("url") String url,
                       @Param("enabled") boolean enabled);

    @Query(value = """
            SELECT * FROM feed_sources
            WHERE enabled = true
              AND (lease_until IS NULL OR lease_until <= :now)
              AND (next_poll_at IS NULL OR next_poll_at <= :now)
              AND (last_attempt_at IS NULL OR last_attempt_at <= :now)
            ORDER BY last_attempt_at NULLS FIRST, id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<FeedSource> findClaimable(@Param("now") Instant now, @Param("limit") int limit);

    default List<FeedSource> findClaimable(Instant now) {
        return findClaimable(now, 100);
    }

    @Modifying
    @Query(value = "UPDATE feed_sources SET lease_owner = :owner, lease_until = :leaseUntil WHERE id = :id", nativeQuery = true)
    int claimLease(@Param("id") Long id, @Param("owner") String owner, @Param("leaseUntil") Instant leaseUntil);

    @Transactional
    @Query(value = """
            WITH candidates AS (
                SELECT id FROM feed_sources
                WHERE enabled = true
                  AND (lease_until IS NULL OR lease_until <= :now)
                  AND (next_poll_at IS NULL OR next_poll_at <= :now)
                  AND (last_attempt_at IS NULL OR last_attempt_at <= :now)
                ORDER BY last_attempt_at NULLS FIRST, id
                LIMIT :limit
                FOR UPDATE SKIP LOCKED
            ),
            updated AS (
                UPDATE feed_sources
                SET lease_owner = :owner,
                    lease_until = :leaseUntil,
                    last_attempt_at = :now
                WHERE id IN (SELECT id FROM candidates)
                RETURNING *
            )
            SELECT * FROM updated
            """, nativeQuery = true)
    List<FeedSource> claimDueSourcesAtomic(@Param("now") Instant now,
                                          @Param("owner") String owner,
                                          @Param("leaseUntil") Instant leaseUntil,
                                          @Param("limit") int limit);

    default List<FeedSource> claimDueSourcesAtomic(Instant now, String owner, Instant leaseUntil) {
        return claimDueSourcesAtomic(now, owner, leaseUntil, 100);
    }

    /**
     * Atomically leases the given sources that are still enabled, unleased
     * (or lease-expired) and not backed off, stamping the attempt time.
     * The caller computes which ids are due from its cadence policy; this
     * query keeps the claim race-free across poller replicas.
     */
    @Transactional
    @Query(value = """
            WITH candidates AS (
                SELECT id FROM feed_sources
                WHERE id IN (:ids)
                  AND enabled = true
                  AND (lease_until IS NULL OR lease_until <= :now)
                  AND (next_poll_at IS NULL OR next_poll_at <= :now)
                FOR UPDATE SKIP LOCKED
            ),
            updated AS (
                UPDATE feed_sources
                SET lease_owner = :owner,
                    lease_until = :leaseUntil,
                    last_attempt_at = :now
                WHERE id IN (SELECT id FROM candidates)
                RETURNING *
            )
            SELECT * FROM updated
            """, nativeQuery = true)
    List<FeedSource> claimByIds(@Param("ids") List<Long> ids,
                                @Param("now") Instant now,
                                @Param("owner") String owner,
                                @Param("leaseUntil") Instant leaseUntil);

    @Modifying
    @Transactional
    @Query(value = "UPDATE feed_sources SET lease_owner = NULL, lease_until = NULL WHERE id = :id", nativeQuery = true)
    int releaseLease(@Param("id") Long id);

    @Modifying
    @Transactional
    @Query(value = "UPDATE feed_sources SET lease_owner = NULL, lease_until = NULL WHERE id = :id AND lease_owner = :owner", nativeQuery = true)
    int releaseLease(@Param("id") Long id, @Param("owner") String owner);

    /**
     * Release every lease held by this worker. Used by the graceful shutdown
     * hook so a clean exit does not strand sources until lease expiry.
     */
    @Modifying
    @Transactional
    @Query(value = "UPDATE feed_sources SET lease_owner = NULL, lease_until = NULL WHERE lease_owner = :owner", nativeQuery = true)
    int releaseAllLeasesOwnedBy(@Param("owner") String owner);
}
