package ca.feedline.repository;

import ca.feedline.domain.FeedFetchWindow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;

public interface FeedFetchWindowRepository extends JpaRepository<FeedFetchWindow, Long> {
    @Query("SELECT MAX(w.windowSize) FROM FeedFetchWindow w WHERE w.sourceId = :sourceId AND w.fetchedAt >= :since")
    Integer findMaxWindowSizeSince(@Param("sourceId") Long sourceId, @Param("since") Instant since);

    @Query("SELECT w.sourceId, MAX(w.windowSize) FROM FeedFetchWindow w WHERE w.fetchedAt >= :since GROUP BY w.sourceId")
    List<Object[]> findMaxWindowSizesSince(@Param("since") Instant since);

    @Modifying
    @Transactional
    @Query("DELETE FROM FeedFetchWindow w WHERE w.fetchedAt < :cutoff")
    int deleteFetchedBefore(@Param("cutoff") Instant cutoff);
}
