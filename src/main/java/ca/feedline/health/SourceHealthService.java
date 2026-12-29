package ca.feedline.health;

import ca.feedline.config.FeedProperties;
import ca.feedline.domain.FeedSource;
import ca.feedline.repository.FeedFetchWindowRepository;
import ca.feedline.repository.FeedSourceRepository;
import ca.feedline.repository.IngestSkipRepository;
import ca.feedline.service.FeedPollerService;
import ca.feedline.service.FeedlineMetrics;
import ca.feedline.service.PollCadence;
import ca.feedline.service.PoisonErrorSanitizer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class SourceHealthService {

    private final FeedSourceRepository sources;
    private final FeedFetchWindowRepository fetchWindows;
    private final IngestSkipRepository skips;
    private final FeedPollerService poller;
    private final FeedProperties config;
    private final PollCadence cadencePolicy;
    private FeedlineMetrics metrics;

    public SourceHealthService(FeedSourceRepository sources, IngestSkipRepository skips,
                               FeedPollerService poller, FeedProperties config,
                               FeedFetchWindowRepository fetchWindows, PollCadence cadencePolicy) {
        this.sources = sources;
        this.skips = skips;
        this.poller = poller;
        this.config = config;
        this.fetchWindows = fetchWindows;
        this.cadencePolicy = cadencePolicy;
    }

    @Autowired(required = false)
    public void setMetrics(FeedlineMetrics metrics) {
        if (metrics != null) {
            this.metrics = metrics;
        }
    }

    public boolean schedulingEnabled() {
        return config.isSchedulingEnabled();
    }

    public Duration pollInterval() {
        String raw = config.getPollDelay();
        if (raw == null || raw.isBlank()) {
            return Duration.ofSeconds(60);
        }
        String trimmed = raw.trim();
        if (trimmed.matches("\\d+")) {
            return Duration.ofMillis(Long.parseLong(trimmed));
        }
        try {
            return Duration.parse(trimmed);
        } catch (Exception e) {
            return Duration.ofSeconds(60);
        }
    }

    public Instant lastCompletedPollCycle() {
        return poller.getLastCompletedPollCycle();
    }

    public Duration sourcePollInterval(FeedSource source) {
        if (source == null || cadencePolicy == null) {
            return pollInterval();
        }
        Duration interval = cadencePolicy.intervalFor(source.getName(), source.getUrl());
        return interval == null ? pollInterval() : interval;
    }

    public boolean heartbeatStale() {
        if (!config.isSchedulingEnabled()) {
            return false;
        }
        Instant heartbeat = lastCompletedPollCycle();
        return heartbeat == null
                || Duration.between(heartbeat, Instant.now()).compareTo(pollInterval().multipliedBy(2)) > 0;
    }

    public Duration contentFreshnessThreshold() {
        Duration threshold = config.getContentFreshnessThreshold();
        return threshold == null || threshold.isNegative() ? Duration.ofDays(7) : threshold;
    }

    public Duration contentFreshnessThreshold(FeedSource source) {
        String cadence = resolveCadence(source);
        if (isLowFrequency(cadence)) {
            return Duration.ofDays(35);
        }
        return contentFreshnessThreshold();
    }

    public Duration freshnessWindow(FeedSource source) {
        return contentFreshnessThreshold(source);
    }

    public Duration freshnessThreshold(FeedSource source) {
        return contentFreshnessThreshold(source);
    }

    private String resolveCadence(FeedSource source) {
        if (source == null) {
            return "daily";
        }
        String fromSource = source.getCadenceClass();
        if (!fromSource.isBlank()) {
            return fromSource;
        }
        if (config.getSources() != null) {
            for (FeedProperties.Source cfg : config.getSources()) {
                if (cfg == null) {
                    continue;
                }
                if (cfg.getUrl() != null && cfg.getUrl().equals(source.getUrl())) {
                    return cfg.getCadenceClass();
                }
                if (cfg.getName() != null && cfg.getName().equals(source.getName())) {
                    return cfg.getCadenceClass();
                }
            }
        }
        return "daily";
    }

    private static boolean isLowFrequency(String cadence) {
        if (cadence == null) {
            return false;
        }
        String normalized = cadence.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return normalized.equals("lowfrequencyofficial") || normalized.equals("lowfrequency");
    }

    public String contentFreshness(FeedSource source, Instant now) {
        Instant lastNewItem = source.getLastNewItemAt();
        if (lastNewItem == null) {
            return "UNKNOWN";
        }
        return Duration.between(lastNewItem, now).compareTo(contentFreshnessThreshold(source)) > 0
                ? "STALE" : "CURRENT";
    }

    public SourceHealthDetail healthFor(FeedSource source) {
        Instant now = Instant.now();
        Integer maxWindow = fetchWindows.findMaxWindowSizeSince(source.getId(), now.minus(7, java.time.temporal.ChronoUnit.DAYS));
        return healthFor(source, now, maxWindow,
                skips.countBySourceId(source.getId()),
                skips.sumOccurrencesBySourceId(source.getId()));
    }

    /**
     * Core detail builder. {@code maxWindow}, {@code skipCount}, and
     * {@code skipSum} are supplied by the caller; {@link #aggregate()} and
     * {@link #scorecards()} batch them into per-source maps to avoid an N+1
     * of per-source window/skip queries.
     */
    private SourceHealthDetail healthFor(FeedSource source, Instant now, Integer maxWindow,
                                         Long skipCount, Long skipSum) {
        // Staleness keeps its meaning (two poll intervals) but uses the
        // source's own cadence, otherwise a 5-minute source would look
        // degraded between every poll.
        Duration interval = sourcePollInterval(source);
        Instant lastAttempt = source.getLastAttemptAt();
        Instant lastSuccess = source.getLastSuccessAt();
        String state;
        boolean backoff = false;
        if (!source.isEnabled()) {
            state = "DISABLED";
        } else if (lastAttempt == null) {
            state = "UNKNOWN";
        } else {
            boolean lastAttemptFailed = source.getLastErrorClass() != null;
            boolean stale = lastSuccess == null
                    || Duration.between(lastSuccess, now).compareTo(interval.multipliedBy(2)) > 0;
            boolean rateLimited = isBackoffClass(source.getLastErrorClass());
            backoff = rateLimited && source.getNextPollAt() != null && source.getNextPollAt().isAfter(now);
            if (backoff) {
                state = "BACKOFF";
            } else if (lastAttemptFailed || stale) {
                state = "DEGRADED";
            } else {
                state = "UP";
            }
        }
        Long secondsSince = (lastSuccess == null) ? null : Duration.between(lastSuccess, now).toSeconds();
        boolean validatorsPresent = source.getEtag() != null || source.getLastModified() != null;
        Instant sevenDaysAgo = now.minus(7, java.time.temporal.ChronoUnit.DAYS);
        boolean newItemInTrailing7d = source.getLastNewItemAt() != null
                && !source.getLastNewItemAt().isBefore(sevenDaysAgo);
        boolean lowFrequencyOfficial = isLowFrequency(resolveCadence(source));
        return new SourceHealthDetail(
                source.getId(),
                source.getName(),
                state,
                lastAttempt,
                lastSuccess,
                source.getLastErrorClass(),
                source.getLastErrorAt(),
                PoisonErrorSanitizer.sanitize(source.getLastError()),
                source.getNextPollAt(),
                backoff,
                source.getConsecutiveFailures(),
                validatorsPresent,
                secondsSince,
                source.getLastNewItemAt(),
                contentFreshness(source, now),
                interval.toSeconds(),
                skipCount == null ? 0L : skipCount,
                skipSum == null ? 0L : skipSum,
                maxWindow,
                newItemInTrailing7d,
                lowFrequencyOfficial
        );
    }

    private static boolean isBackoffClass(String errorClass) {
        return "HTTP_429".equals(errorClass)
                || "HTTP_503".equals(errorClass)
                || "RATE_LIMITED".equals(errorClass);
    }

    public SourcesHealth aggregate() {
        Duration interval = pollInterval();
        Instant now = Instant.now();
        Instant sevenDaysAgo = now.minus(7, java.time.temporal.ChronoUnit.DAYS);
        List<FeedSource> all = sources.findAll();
        Map<Long, Integer> maxWindows = toMaxWindowMap(fetchWindows.findMaxWindowSizesSince(sevenDaysAgo));
        Map<Long, Long> skipCounts = toSkipCountMap(skips.countBySourceIdGrouped());
        Map<Long, Long> skipSums = toSkipSumMap(skips.sumOccurrencesBySourceIdGrouped());
        List<SourceHealthDetail> details = new ArrayList<>(all.size());
        for (FeedSource source : all) {
            details.add(healthFor(source, now,
                    maxWindows.get(source.getId()),
                    skipCounts.get(source.getId()),
                    skipSums.get(source.getId())));
        }
        Instant heartbeat = lastCompletedPollCycle();
        boolean heartbeatStale = heartbeatStale();
        boolean anyDegraded = details.stream()
                .anyMatch(d -> "DEGRADED".equals(d.state()) || "BACKOFF".equals(d.state()));
        String sourcesStatus = (!heartbeatStale && !anyDegraded) ? "UP" : "DEGRADED";
        updateMetrics(details);
        return new SourcesHealth(sourcesStatus, sourcesStatus, heartbeat, heartbeatStale,
                interval.toSeconds(), details);
    }

    public List<SourceScorecard> scorecards() {
        Instant now = Instant.now();
        Instant sevenDaysAgo = now.minus(7, java.time.temporal.ChronoUnit.DAYS);
        List<FeedSource> all = sources.findAll();
        Map<Long, Integer> maxWindows = toMaxWindowMap(fetchWindows.findMaxWindowSizesSince(sevenDaysAgo));
        Map<Long, Long> skipCounts = toSkipCountMap(skips.countBySourceIdGrouped());
        Map<Long, Long> skipSums = toSkipSumMap(skips.sumOccurrencesBySourceIdGrouped());
        return all.stream()
                .map(source -> healthFor(source, now,
                        maxWindows.get(source.getId()),
                        skipCounts.get(source.getId()),
                        skipSums.get(source.getId())))
                .map(SourceScorecardCalculator::score)
                .sorted(java.util.Comparator.comparing(SourceScorecard::id, java.util.Comparator.nullsLast(Long::compareTo)))
                .toList();
    }

    private static Map<Long, Integer> toMaxWindowMap(List<Object[]> rows) {
        Map<Long, Integer> map = new HashMap<>();
        for (Object[] r : rows) {
            if (r.length >= 2 && r[0] != null && r[1] != null) {
                map.put(((Number) r[0]).longValue(), ((Number) r[1]).intValue());
            }
        }
        return map;
    }

    private static Map<Long, Long> toSkipCountMap(List<Object[]> rows) {
        Map<Long, Long> map = new HashMap<>();
        for (Object[] r : rows) {
            if (r.length >= 2 && r[0] != null && r[1] != null) {
                map.put(((Number) r[0]).longValue(), ((Number) r[1]).longValue());
            }
        }
        return map;
    }

    private static Map<Long, Long> toSkipSumMap(List<Object[]> rows) {
        Map<Long, Long> map = new HashMap<>();
        for (Object[] r : rows) {
            if (r.length >= 2 && r[0] != null && r[1] != null) {
                map.put(((Number) r[0]).longValue(), ((Number) r[1]).longValue());
            }
        }
        return map;
    }

    private void updateMetrics(List<SourceHealthDetail> details) {
        if (metrics == null) {
            return;
        }
        Map<String, Long> counts = new LinkedHashMap<>();
        long active = 0L;
        for (SourceHealthDetail detail : details) {
            String state = metricState(detail.state());
            counts.merge(state, 1L, Long::sum);
            if (!"DISABLED".equals(detail.state())) {
                active++;
            }
        }
        metrics.updateSourceHealth(counts, active);
    }

    private static String metricState(String state) {
        if (state == null) {
            return "unknown";
        }
        return switch (state) {
            case "UP" -> "healthy";
            case "DEGRADED" -> "degraded";
            case "BACKOFF" -> "backoff";
            case "DISABLED" -> "disabled";
            default -> "unknown";
        };
    }

    public Optional<SourceHealthDetail> findById(Long id) {
        return sources.findById(id).map(this::healthFor);
    }
}
