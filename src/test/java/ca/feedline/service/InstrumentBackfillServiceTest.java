package ca.feedline.service;

import ca.feedline.domain.FeedSource;
import ca.feedline.domain.Item;
import ca.feedline.repository.FeedSourceRepository;
import ca.feedline.repository.ItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(properties = {
        "feed.scheduling-enabled=false",
        "feed.poll-delay=86400000",
        "feed.instrument-backfill.enabled=true"
})
class InstrumentBackfillServiceTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16.16-alpine")
            .withDatabaseName("feedline")
            .withUsername("feedline")
            .withPassword("feedline");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired private PlatformTransactionManager txManager;
    @Autowired private FeedSourceRepository feedSources;
    @Autowired private ItemRepository items;
    @Autowired private InstrumentBackfillService backfillService;

    @BeforeEach
    void clean() {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.executeWithoutResult(status -> {
            items.deleteAll();
            feedSources.deleteAll();
        });
    }

    @Test
    void fillsVersionZeroBatch() {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.executeWithoutResult(status -> {
            FeedSource src = feedSources.save(new FeedSource("Alpha Wire", "https://alpha.example/rss"));
            items.save(item(src, "g1", "Gold and silver rally as dollar slips", Instant.parse("2026-12-07T10:00:00Z")));
            items.save(item(src, "g2", "Local council approves park plan", Instant.parse("2026-12-07T11:00:00Z")));
        });

        int updated = backfillService.backfillBatch();
        assertThat(updated).isEqualTo(2);

        List<Item> all = items.findAll();
        assertThat(all).hasSize(2);
        Item gold = all.stream().filter(i -> i.getGuid().equals("g1")).findFirst().orElseThrow();
        Item other = all.stream().filter(i -> i.getGuid().equals("g2")).findFirst().orElseThrow();
        assertThat(gold.getExtractionVersion()).isEqualTo(InstrumentExtractionService.VERSION);
        assertThat(gold.getExtractedInstruments()).contains("GOLD");
        assertThat(gold.getExtractedInstruments()).contains("SILVER");
        assertThat(other.getExtractionVersion()).isEqualTo(InstrumentExtractionService.VERSION);
        assertThat(other.getExtractedInstruments()).isEmpty();
    }

    @Test
    void secondRunIsNoOp() {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.executeWithoutResult(status -> {
            FeedSource src = feedSources.save(new FeedSource("Alpha Wire", "https://alpha.example/rss"));
            items.save(item(src, "g1", "EUR/USD rebounds after CPI", Instant.parse("2026-12-07T10:00:00Z")));
        });

        assertThat(backfillService.backfillBatch()).isEqualTo(1);
        assertThat(backfillService.backfillBatch()).isEqualTo(0);

        Item item = items.findAll().get(0);
        assertThat(item.getExtractionVersion()).isEqualTo(InstrumentExtractionService.VERSION);
        assertThat(item.getExtractedInstruments()).isEqualTo("EURUSD");
    }

    private static Item item(FeedSource source, String guid, String title, Instant fetchedAt) {
        Item item = new Item();
        item.setSource(source);
        item.setGuid(guid);
        item.setLink("https://example.test/" + guid);
        item.setTitle(title);
        item.setSummary("");
        item.setPublishedAt(fetchedAt);
        item.setFetchedAt(fetchedAt);
        return item;
    }
}
