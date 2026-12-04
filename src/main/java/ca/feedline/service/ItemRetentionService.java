package ca.feedline.service;

import ca.feedline.config.FeedProperties;
import ca.feedline.repository.ItemRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
@ConditionalOnProperty(name = "feed.retention.enabled", havingValue = "true", matchIfMissing = true)
public class ItemRetentionService {

    private static final Logger log = LoggerFactory.getLogger(ItemRetentionService.class);
    private static final int MAX_BATCHES = 1000;

    private final ItemRepository items;
    private final FeedProperties feedProperties;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean(true);

    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring injection")
    public ItemRetentionService(ItemRepository items, FeedProperties feedProperties, Clock clock) {
        this.items = items;
        this.feedProperties = feedProperties;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    @PreDestroy
    public void shutdown() {
        running.set(false);
        log.info("Item retention stopped accepting new runs");
    }

    @Scheduled(cron = "${feed.retention.cron:0 30 3 * * *}")
    public void scheduledRetention() {
        if (!running.get()) {
            return;
        }
        runRetention();
    }

    public int runRetention() {
        if (!feedProperties.getRetention().isEnabled()) {
            return 0;
        }
        int batchSize = Math.max(1, feedProperties.getRetention().getBatchSize());
        Instant cutoff = clock.instant().minus(feedProperties.getRetention().getItemRetention());
        int totalDeleted = 0;
        int batches = 0;
        while (batches < MAX_BATCHES) {
            int deleted = items.deleteFetchedBefore(cutoff, batchSize);
            totalDeleted += deleted;
            batches++;
            if (deleted < batchSize) {
                break;
            }
        }
        if (totalDeleted > 0) {
            log.info("Item retention deleted {} items fetched before {}", totalDeleted, cutoff);
        } else {
            log.debug("Item retention deleted 0 items fetched before {}", cutoff);
        }
        return totalDeleted;
    }
}
