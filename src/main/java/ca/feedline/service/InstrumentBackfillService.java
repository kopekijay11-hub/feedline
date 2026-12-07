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
 * Bounded backfill of derived instrument columns for items ingested before
 * instrument extraction existed. Idempotent: rows at the current version are
 * never reprocessed.
 */
@Service
@ConditionalOnProperty(name = "feed.instrument-backfill.enabled", havingValue = "true", matchIfMissing = true)
@SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "injected Spring collaborators are stored as-is")
public class InstrumentBackfillService {

    private static final Logger log = LoggerFactory.getLogger(InstrumentBackfillService.class);
    static final int BATCH_SIZE = 500;

    private final ItemRepository items;
    private final InstrumentExtractionService extractor;
    private volatile boolean completedLogged;

    public InstrumentBackfillService(ItemRepository items, InstrumentExtractionService extractor) {
        this.items = items;
        this.extractor = extractor;
    }

    @Scheduled(fixedDelayString = "${feed.instrument-backfill.interval-ms:60000}")
    public int backfillBatch() {
        if (items == null || extractor == null) {
            return 0;
        }
        List<Item> batch = items.findFirst500ByExtractionVersionOrderByIdAsc(0);
        if (batch.isEmpty()) {
            if (!completedLogged) {
                log.info("Instrument backfill complete: no version-0 items remain");
                completedLogged = true;
            } else {
                log.debug("Instrument backfill no-op: no version-0 items remain");
            }
            return 0;
        }
        completedLogged = false;
        for (Item item : batch) {
            item.setExtractedInstruments(String.join(",", extractor.extract(item.getTitle(), item.getSummary())));
            item.setExtractionVersion(InstrumentExtractionService.VERSION);
        }
        items.saveAll(batch);
        log.info("Instrument backfill updated {} items to version {}", batch.size(), InstrumentExtractionService.VERSION);
        return batch.size();
    }
}
