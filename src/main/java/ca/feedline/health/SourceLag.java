package ca.feedline.health;

/**
 * Publish-to-first-seen lag for one source over a trailing window.
 *
 * <p>Lag is {@code fetchedAt - publishedAt} in seconds. {@code itemCount} counts
 * every item first fetched in the window; items with a null {@code publishedAt}
 * are also counted by {@code nullPublishedCount} and cannot contribute a lag.
 * Negative lags (publishedAt after fetchedAt: future-dated or clock skew) are
 * counted by {@code negativeLagCount} and excluded from {@code medianLagSeconds},
 * {@code p90LagSeconds} and {@code maxLagSeconds}. Those three are null when the
 * source has no item with a non-negative lag in the window.
 */
public record SourceLag(
        String sourceName,
        long itemCount,
        Long medianLagSeconds,
        Long p90LagSeconds,
        Long maxLagSeconds,
        long nullPublishedCount,
        long negativeLagCount
) {
}
