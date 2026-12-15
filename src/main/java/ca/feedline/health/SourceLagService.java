package ca.feedline.health;

import ca.feedline.repository.ItemRepository;
import ca.feedline.repository.SourceLagAggregate;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Read-only per-source publish-to-first-seen lag statistics over a trailing
 * window.
 *
 * <p>The window is parameterized in days (default 7) and clamped to 1..30. All
 * aggregation happens in one deterministic SQL query; see
 * {@link ItemRepository#findSourceLagStats(Instant)} for the lag definitions.
 */
@Service
public class SourceLagService {

    static final int DEFAULT_DAYS = 7;
    static final int MIN_DAYS = 1;
    static final int MAX_DAYS = 30;

    private final ItemRepository items;

    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "injected Spring repository")
    public SourceLagService(ItemRepository items) {
        this.items = items;
    }

    public List<SourceLag> lags() {
        return lags(DEFAULT_DAYS);
    }

    public List<SourceLag> lags(int days) {
        Instant cutoff = Instant.now().minus(clamp(days), ChronoUnit.DAYS);
        return items.findSourceLagStats(cutoff).stream()
                .map(SourceLagService::toLag)
                .toList();
    }

    static int clamp(int days) {
        return Math.max(MIN_DAYS, Math.min(MAX_DAYS, days));
    }

    private static SourceLag toLag(SourceLagAggregate row) {
        return new SourceLag(
                row.getSourceName(),
                row.getItemCount(),
                row.getMedianLagSeconds(),
                row.getP90LagSeconds(),
                row.getMaxLagSeconds(),
                row.getNullPublishedCount(),
                row.getNegativeLagCount());
    }
}
