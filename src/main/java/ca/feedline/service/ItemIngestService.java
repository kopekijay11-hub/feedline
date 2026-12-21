package ca.feedline.service;

import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.domain.OutboxEvent;
import ca.feedline.dto.ItemIngestedEvent;
import ca.feedline.repository.FeedSourceRepository;
import ca.feedline.repository.ItemRepository;
import ca.feedline.repository.OutboxEventRepository;
import ca.feedline.service.FeedlineMetrics;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rometools.rome.feed.synd.SyndEntry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

@Service
public class ItemIngestService {

    private static final String ITEM_DUPLICATE_CONSTRAINT = "uq_items_source_guid";

    static final String TITLE_TOO_LONG = "TITLE_TOO_LONG";
    static final String NUL_BYTE = "NUL_BYTE";
    static final String DUPLICATE = "DUPLICATE";
    static final String DATA_INTEGRITY = "DATA_INTEGRITY";
    static final String VALIDATION = "VALIDATION";
    static final String GUID_ERROR = "GUID_ERROR";
    static final String INGEST_ERROR = "INGEST_ERROR";

    private final FeedNormalizer normalizer;
    private final ItemRepository items;
    private final FeedSourceRepository feedSources;
    private final OutboxEventRepository outboxEvents;
    private final ObjectMapper objectMapper;
    private final String topic;
    private final boolean outboxEnabled;
    private final TransactionTemplate txTemplate;
    private FeedlineMetrics metrics;
    private InstrumentExtractionService instrumentExtraction;
    private EventTypeClassificationService eventTypeClassification;

    @Autowired
    public ItemIngestService(FeedNormalizer normalizer, ItemRepository items, FeedSourceRepository feedSources,
                             OutboxEventRepository outboxEvents, ObjectMapper objectMapper,
                             @Value("${feed.outbox.topic:feedline.items.ingested}") String topic,
                             @Value("${feed.outbox.enabled:true}") boolean outboxEnabled,
                             PlatformTransactionManager transactionManager) {
        this(normalizer, items, feedSources, outboxEvents, objectMapper, topic, outboxEnabled, transactionManager, null);
    }

    public ItemIngestService(FeedNormalizer normalizer, ItemRepository items, FeedSourceRepository feedSources,
                             OutboxEventRepository outboxEvents, ObjectMapper objectMapper,
                             @Value("${feed.outbox.topic:feedline.items.ingested}") String topic,
                             @Value("${feed.outbox.enabled:true}") boolean outboxEnabled,
                             PlatformTransactionManager transactionManager, FeedlineMetrics metrics) {
        this.normalizer = normalizer;
        this.items = items;
        this.feedSources = feedSources;
        this.outboxEvents = outboxEvents;
        this.objectMapper = objectMapper;
        this.topic = topic;
        this.outboxEnabled = outboxEnabled;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.metrics = metrics;
    }

    @Autowired(required = false)
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring injection")
    public void setMetrics(FeedlineMetrics metrics) {
        if (metrics != null) {
            this.metrics = metrics;
        }
    }

    @Autowired(required = false)
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring injection")
    public void setInstrumentExtractionService(InstrumentExtractionService service) {
        this.instrumentExtraction = service;
    }

    @Autowired(required = false)
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring injection")
    public void setEventTypeClassificationService(EventTypeClassificationService service) {
        this.eventTypeClassification = service;
    }

    public ItemIngestResult ingest(FeedSource source, SyndEntry entry, Instant fetchedAt) {
        return ingest(source, entry, fetchedAt, -1);
    }

    /**
     * Ingests one feed entry. {@code index} is the entry's position in the
     * fetched feed, used to disambiguate synthetic GUIDs for entries that carry
     * neither a GUID nor a link; a negative index keeps the historic
     * position-independent behaviour.
     */
    public ItemIngestResult ingest(FeedSource source, SyndEntry entry, Instant fetchedAt, int index) {
        String guid;
        try {
            guid = normalizer.guidFor(entry, index);
        } catch (RuntimeException e) {
            throw new ItemIngestFailure("UNKNOWN", GUID_ERROR, e);
        }

        try {
            return txTemplate.execute(status -> {
                FeedSource managedSource = feedSources.findById(source.getId()).orElse(source);
                Item item = normalizer.normalize(entry, managedSource, fetchedAt, index);
                if (items.findBySourceIdAndGuid(source.getId(), item.getGuid()).isPresent()) {
                    if (metrics != null) {
                        metrics.recordIngestDuplicate();
                    }
                    return new ItemIngestResult(guid, false);
                }
                if (instrumentExtraction != null) {
                    item.setExtractedInstruments(String.join(",", instrumentExtraction.extract(item.getTitle(), item.getSummary())));
                    item.setExtractionVersion(InstrumentExtractionService.VERSION);
                }
                if (eventTypeClassification != null) {
                    item.setEventType(eventTypeClassification.classify(item.getTitle(), item.getSummary()));
                    item.setEventTypeVersion(EventTypeClassificationService.VERSION);
                }
                items.saveAndFlush(item);
                if (outboxEnabled) {
                    outboxEvents.saveAndFlush(outboxEventFor(item));
                }
                if (metrics != null) {
                    metrics.recordIngestInserted();
                }
                return new ItemIngestResult(guid, true);
            });
        } catch (RuntimeException e) {
            String failureClass = classify(e);
            if (DUPLICATE.equals(failureClass)) {
                if (metrics != null) {
                    metrics.recordIngestDuplicate();
                }
                return new ItemIngestResult(guid, false);
            }
            throw new ItemIngestFailure(guid, failureClass, e);
        }
    }

    private OutboxEvent outboxEventFor(Item item) {
        String eventKey = item.getSource().getId() + ":" + item.getGuid();
        ItemIngestedEvent event = new ItemIngestedEvent(
                1,
                eventKey,
                "ItemIngested",
                item.getId(),
                item.getSource().getId(),
                item.getGuid(),
                item.getTitle(),
                item.getLink(),
                item.getPublishedAt(),
                item.getFetchedAt().truncatedTo(ChronoUnit.SECONDS),
                item.getFetchedAt().truncatedTo(ChronoUnit.SECONDS));
        try {
            OutboxEvent outbox = new OutboxEvent(item.getId(), topic, eventKey, objectMapper.writeValueAsString(event));
            outbox.setSchemaVersion(1);
            return outbox;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize ingested item event", e);
        }
    }

    private String classify(RuntimeException failure) {
        SqlSignature sql = firstSqlSignature(failure);
        if (sql != null) {
            if ("23505".equals(sql.sqlState())) {
                return isItemDuplicate(sql) ? DUPLICATE : DATA_INTEGRITY;
            }
            if ("23514".equals(sql.sqlState()) && sql.constraintName() != null
                    && sql.constraintName().toLowerCase(Locale.ROOT).contains("title")) {
                return TITLE_TOO_LONG;
            }
            if (containsNulByte(sql.message())) {
                return NUL_BYTE;
            }
        }

        String message = rootMessage(failure).toLowerCase(Locale.ROOT);
        if (message.contains(ITEM_DUPLICATE_CONSTRAINT)) {
            return DUPLICATE;
        }
        if (message.contains("ck_items_title_max_length")
                || message.contains("char_length(title)")
                || message.contains("value too long")) {
            return TITLE_TOO_LONG;
        }
        if (containsNulByte(message)) {
            return NUL_BYTE;
        }
        if (failure instanceof DataIntegrityViolationException) {
            return DATA_INTEGRITY;
        }
        if (failure instanceof IllegalArgumentException) {
            return VALIDATION;
        }
        return INGEST_ERROR;
    }

    private static SqlSignature firstSqlSignature(Throwable failure) {
        Throwable cursor = failure;
        while (cursor != null) {
            if (cursor instanceof org.hibernate.exception.ConstraintViolationException violation) {
                SQLException sql = violation.getSQLException();
                return new SqlSignature(sql.getSQLState(), violation.getConstraintName(), sql.getMessage());
            }
            if (cursor instanceof SQLException sql) {
                return new SqlSignature(sql.getSQLState(), null, sql.getMessage());
            }
            cursor = cursor.getCause();
        }
        return null;
    }

    private static boolean isItemDuplicate(SqlSignature sql) {
        String constraint = sql.constraintName();
        if (constraint != null && constraint.toLowerCase(Locale.ROOT).contains(ITEM_DUPLICATE_CONSTRAINT)) {
            return true;
        }
        String message = sql.message();
        return message != null && message.toLowerCase(Locale.ROOT).contains(ITEM_DUPLICATE_CONSTRAINT);
    }

    private static boolean containsNulByte(String message) {
        if (message == null) {
            return false;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("0x00") || lower.contains("\\u0000") || lower.contains("nul byte");
    }

    private static String rootMessage(Throwable failure) {
        StringBuilder message = new StringBuilder();
        Throwable cursor = failure;
        while (cursor != null) {
            if (cursor.getMessage() != null) {
                message.append(cursor.getMessage()).append(' ');
            }
            cursor = cursor.getCause();
        }
        return message.toString();
    }

    private record SqlSignature(String sqlState, String constraintName, String message) {
    }
}
