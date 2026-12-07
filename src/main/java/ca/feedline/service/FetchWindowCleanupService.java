package ca.feedline.service;

import ca.feedline.repository.FeedFetchWindowRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Purges the operational {@code feed_fetch_windows} telemetry after 8 days
 * (the 7-day SPARSE_WINDOW observation window plus a one-day margin). These
 * rows are telemetry, not history; they must not accumulate.
 */
@Service
@ConditionalOnProperty(value = "feed.fetch-window-cleanup.enabled", matchIfMissing = true)
public class FetchWindowCleanupService {

    private static final Logger log = LoggerFactory.getLogger(FetchWindowCleanupService.class);
    private static final int RETAIN_DAYS = 8;

    private final FeedFetchWindowRepository fetchWindows;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean(true);

    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring injection")
    public FetchWindowCleanupService(FeedFetchWindowRepository fetchWindows, Clock clock) {
        this.fetchWindows = fetchWindows;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    @PreDestroy
    public void shutdown() {
        running.set(false);
        log.info("Fetch window cleanup stopped accepting new runs");
    }

    @Scheduled(cron = "${feed.fetch-window-cleanup.cron:0 15 * * * *}")
    public void scheduledCleanup() {
        if (!running.get()) {
            return;
        }
        cleanup();
    }

    @Transactional
    @SuppressFBWarnings(value = "NM_CONFUSING",
            justification = "Named for symmetry with the repository purge; distinct from OutboxCleanupService.cleanUp")
    public int cleanup() {
        if (!running.get()) {
            return 0;
        }
        Instant cutoff = clock.instant().minus(RETAIN_DAYS, ChronoUnit.DAYS);
        int deleted = fetchWindows.deleteFetchedBefore(cutoff);
        if (deleted > 0) {
            log.info("Fetch window cleanup deleted {} rows older than {}", deleted, cutoff);
        } else {
            log.debug("Fetch window cleanup deleted 0 rows older than {}", cutoff);
        }
        return deleted;
    }
}
