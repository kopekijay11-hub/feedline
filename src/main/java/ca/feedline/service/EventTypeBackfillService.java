package ca.feedline.service;

import ca.feedline.domain.Item;
import ca.feedline.repository.ItemRepository;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Bounded backfill of derived event-type columns for items ingested before
 * event-type classification existed. Idempotent: rows at the current version are
 * never reprocessed.
 */
@Service
@ConditionalOnProperty(name = "feed.event-type-backfill.enabled", havingValue = "true", matchIfMissing = true)
@SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "injected Spring collaborators are stored as-is")
public class EventTypeBackfillService {

    private static final Logger log = LoggerFactory.getLogger(EventTypeBackfillService.class);
    static final int BATCH_SIZE = 500;

    private final ItemRepository items;
    private final EventTypeClassificationService classifier;
    private volatile boolean completedLogged;

    public EventTypeBackfillService(ItemRepository items, EventTypeClassificationService classifier) {
        this.items = items;
        this.classifier = classifier;
    }

    @Scheduled(fixedDelayString = "${feed.event-type-backfill.interval-ms:60000}")
    public int backfillBatch() {
        if (items == null || classifier == null) {
            return 0;
        }
        List<Item> batch = items.findFirst500ByEventTypeVersionOrderByIdAsc(0);
        if (batch.isEmpty()) {
            if (!completedLogged) {
                log.info("Event type backfill complete: no version-0 items remain");
                completedLogged = true;
            } else {
                log.debug("Event type backfill no-op: no version-0 items remain");
            }
            return 0;
        }
        completedLogged = false;
        for (Item item : batch) {
            item.setEventType(classifier.classify(item.getTitle(), item.getSummary()));
            item.setEventTypeVersion(EventTypeClassificationService.VERSION);
        }
        items.saveAll(batch);
        log.info("Event type backfill updated {} items to version {}", batch.size(), EventTypeClassificationService.VERSION);
        return batch.size();
    }
}
