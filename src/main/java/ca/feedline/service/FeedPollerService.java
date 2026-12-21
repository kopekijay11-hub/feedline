package ca.feedline.service;

import ca.feedline.config.FeedProperties;
import ca.feedline.config.FeedProperties.Source;
import ca.feedline.config.SourceRegistryInitializer;
import ca.feedline.domain.FeedFetchWindow;
import ca.feedline.domain.FeedSource;
import ca.feedline.repository.FeedFetchWindowRepository;
import ca.feedline.repository.FeedSourceRepository;
import com.rometools.rome.feed.synd.SyndEntry;
import com.rometools.rome.feed.synd.SyndFeed;
import com.rometools.rome.io.SyndFeedInput;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.StringReader;
import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Polls multiple configured feeds on a fixed delay.
 */
@Service
@SuppressFBWarnings(value = {"DE_MIGHT_IGNORE", "REC_CATCH_EXCEPTION", "NP_NULL_ON_SOME_PATH"}, justification = "defensive")
public class FeedPollerService {

    private static final Logger log = LoggerFactory.getLogger(FeedPollerService.class);

    private final FeedProperties config;
    private final FeedFetcher fetcher;
    private final FeedNormalizer normalizer;
    private final FeedSourceRepository feedSources;
    private final ItemIngestService itemIngest;
    private final IngestSkipRecorder skipRecorder;
    private FeedFetchWindowRepository fetchWindows;
    private FeedlineMetrics metrics;

    private final String workerId;
    private final Duration leaseDuration;
    private final Duration backoffBase;
    private final Duration maxBackoff;
    private final Duration shutdownTimeout;

    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);
    private final AtomicInteger inFlightCycles = new AtomicInteger();
    private final AtomicBoolean startupCatchUp = new AtomicBoolean(true);

    private PollCadence cadencePolicy;

    private volatile Instant lastCompletedPollCycle = null;

    /**
     * Result of one claim pass: the sources leased for this cycle and how many
     * sources were left alone because their cadence interval had not elapsed.
     */
    public record ClaimOutcome(List<FeedSource> claimed, int skippedNotDue) {
        public ClaimOutcome {
            claimed = claimed == null ? List.of() : List.copyOf(claimed);
        }
    }

    @Autowired
    public FeedPollerService(FeedProperties config, FeedFetcher fetcher, FeedNormalizer normalizer,
                             FeedSourceRepository feedSources, ItemIngestService itemIngest,
                             IngestSkipRecorder skipRecorder) {
        this(config, fetcher, normalizer, feedSources, itemIngest, skipRecorder, null, null);
    }

    public FeedPollerService(FeedProperties config, FeedFetcher fetcher, FeedNormalizer normalizer,
                             FeedSourceRepository feedSources, ItemIngestService itemIngest,
                             IngestSkipRecorder skipRecorder, FeedlineMetrics metrics) {
        this(config, fetcher, normalizer, feedSources, itemIngest, skipRecorder, metrics, null);
    }

    public FeedPollerService(FeedProperties config, FeedFetcher fetcher, FeedNormalizer normalizer,
                             FeedSourceRepository feedSources, ItemIngestService itemIngest,
                             IngestSkipRecorder skipRecorder, FeedlineMetrics metrics, String workerIdOverride) {
        this(config, fetcher, normalizer, feedSources, itemIngest, skipRecorder, metrics, workerIdOverride, null);
    }

    public FeedPollerService(FeedProperties config, FeedFetcher fetcher, FeedNormalizer normalizer,
                             FeedSourceRepository feedSources, ItemIngestService itemIngest,
                             IngestSkipRecorder skipRecorder, FeedlineMetrics metrics,
                             String workerIdOverride, SourceRegistryInitializer sourceRegistryInitializer) {
        this.config = config;
        this.fetcher = fetcher;
        this.normalizer = normalizer;
        this.feedSources = feedSources;
        this.itemIngest = itemIngest;
        this.skipRecorder = skipRecorder;
        this.metrics = metrics;
        this.sourceRegistryInitializer = sourceRegistryInitializer;
        if (workerIdOverride != null && !workerIdOverride.isBlank()) {
            this.workerId = workerIdOverride.trim();
        } else {
            this.workerId = resolveWorkerId(config == null ? null : config.getPoller().getWorkerId());
        }
        if (config != null && config.getPoller() != null && config.getPoller().getLeaseDuration() != null) {
            this.leaseDuration = config.getPoller().getLeaseDuration();
        } else {
            this.leaseDuration = Duration.ofMinutes(2);
        }
        if (config != null && config.getPoller() != null && config.getPoller().getBackoffBase() != null) {
            this.backoffBase = config.getPoller().getBackoffBase();
        } else {
            this.backoffBase = Duration.ofSeconds(30);
        }
        if (config != null && config.getPoller() != null && config.getPoller().getMaxBackoff() != null) {
            this.maxBackoff = config.getPoller().getMaxBackoff();
        } else {
            this.maxBackoff = Duration.ofHours(1);
        }
        if (config != null && config.getPoller() != null && config.getPoller().getShutdownTimeout() != null) {
            this.shutdownTimeout = config.getPoller().getShutdownTimeout();
        } else {
            this.shutdownTimeout = Duration.ofSeconds(10);
        }
    }

    private final SourceRegistryInitializer sourceRegistryInitializer;

    @Autowired(required = false)
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring injection")
    public void setMetrics(FeedlineMetrics metrics) {
        if (metrics != null) {
            this.metrics = metrics;
        }
    }

    @Autowired(required = false)
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring injection")
    public void setFetchWindowRepository(FeedFetchWindowRepository fetchWindows) {
        this.fetchWindows = fetchWindows;
    }

    @Autowired(required = false)
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring injection")
    public void setCadencePolicy(PollCadence cadencePolicy) {
        this.cadencePolicy = cadencePolicy;
    }

    public Instant getLastCompletedPollCycle() {
        return lastCompletedPollCycle;
    }

    public String getWorkerId() {
        return workerId;
    }

    public Duration getLeaseDuration() {
        return leaseDuration;
    }

    public boolean isShuttingDown() {
        return shuttingDown.get();
    }

    /**
     * Graceful shutdown hook. Stops claiming new sources, waits a bounded window
     * for an in-flight poll cycle, then releases every lease owned by this
     * worker so a clean exit does not strand sources until lease expiry.
     */
    @PreDestroy
    public void shutdown() {
        shuttingDown.set(true);
        awaitInFlightCycles();
        int released;
        try {
            released = feedSources.releaseAllLeasesOwnedBy(workerId);
        } catch (RuntimeException ex) {
            log.warn("Failed to release leases owned by {} on shutdown: {}", workerId, ex.getMessage());
            if (metrics != null) {
                metrics.recordShutdownLeaseReleaseFailed();
            }
            return;
        }
        log.info("Released {} source lease(s) owned by {} on shutdown", released, workerId);
        if (metrics != null) {
            metrics.recordShutdownLeaseRelease(released);
            metrics.recordShutdown("completed");
        }
    }

    private void awaitInFlightCycles() {
        long deadline = System.nanoTime() + shutdownTimeout.toNanos();
        while (inFlightCycles.get() > 0 && System.nanoTime() < deadline) {
            try {
                Thread.sleep(25L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        if (inFlightCycles.get() > 0) {
            log.warn("Poller shutdown timed out with {} in-flight cycle(s)", inFlightCycles.get());
        }
    }

    /**
     * Blocks until {@link SourceRegistryInitializer} has finished its
     * initial source seeding. This prevents the first scheduled poll cycle
     * from racing with the startup initializer on {@code uq_feed_sources_url}.
     */
    private void waitForSeedingComplete() {
        if (sourceRegistryInitializer == null) {
            return;
        }
        long deadline = System.nanoTime() + shutdownTimeout.toNanos();
        while (!sourceRegistryInitializer.isSeedingComplete() && System.nanoTime() < deadline) {
            try {
                Thread.sleep(25L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        if (!sourceRegistryInitializer.isSeedingComplete()) {
            log.warn("Timed out waiting for source registry seeding to complete; proceeding anyway");
        }
    }

    @Scheduled(fixedDelayString = "${feed.poll-delay:60s}")
    public void pollOnce() {
        if (shuttingDown.get()) {
            return;
        }
        // Wait for source registry seeding to complete on cold boot to avoid
        // racing with SourceRegistryInitializer on uq_feed_sources_url.
        if (sourceRegistryInitializer != null) {
            waitForSeedingComplete();
        }
        // The first cycle after startup polls everything (catch-up); later
        // cycles honour each source's cadence interval.
        boolean firstCycle = startupCatchUp.getAndSet(false);
        inFlightCycles.incrementAndGet();
        long started = System.currentTimeMillis();
        boolean cycleRan = false;
        try {
            skipRecorder.prune(config.getSkipRetention());
            Instant now = Instant.now();

            ClaimOutcome outcome = null;
            try {
                outcome = claimDueSourcesWithStats(now, firstCycle);
            } catch (Exception ex) {
                log.debug("Lease claim path unavailable, falling back to configured sources: {}", ex.getMessage());
                outcome = null;
            }

            if (outcome != null && !outcome.claimed().isEmpty()) {
                cycleRan = true;
                int totalSaved = 0;
                int totalSourcesProcessed = 0;
                for (FeedSource source : outcome.claimed()) {
                    if (shuttingDown.get()) {
                        break;
                    }
                    try {
                        int saved = pollSource(source);
                        totalSaved += saved;
                        totalSourcesProcessed++;
                    } catch (Exception ex) {
                        log.error("Error polling source {}: {}", source.getUrl(), ex.getMessage());
                    }
                }
                log.info("Poll cycle completed: {} sources polled, {} skipped (not due), {} items saved, took {} ms",
                        totalSourcesProcessed, outcome.skippedNotDue(), totalSaved,
                        System.currentTimeMillis() - started);
                lastCompletedPollCycle = Instant.now();
                return;
            }

            if (outcome != null && outcome.skippedNotDue() > 0) {
                log.info("Poll cycle completed: 0 sources polled, {} skipped (not due), 0 items saved, took {} ms",
                        outcome.skippedNotDue(), System.currentTimeMillis() - started);
                lastCompletedPollCycle = Instant.now();
                return;
            }

            List<Source> configuredSources = config.getSources();
            if (configuredSources == null || configuredSources.isEmpty()) {
                log.warn("No feed sources configured - skipping poll");
                return;
            }

            int totalSaved = 0;
            int totalSourcesProcessed = 0;
            int skippedNotDue = 0;

            for (Source sourceConfig : configuredSources) {
                if (shuttingDown.get()) {
                    break;
                }
                if (!sourceConfig.isEnabled()) {
                    log.debug("Skipping disabled source: {}", sourceConfig.getUrl());
                    continue;
                }
                FeedSource stored = findStoredSource(sourceConfig.getUrl());
                if (stored != null && stored.getNextPollAt() != null && stored.getNextPollAt().isAfter(now)) {
                    log.debug("Skipping backing-off source: {}", sourceConfig.getUrl());
                    continue;
                }
                if (!isDue(stored, now, firstCycle)) {
                    skippedNotDue++;
                    log.debug("Skipping not-due source: {}", sourceConfig.getUrl());
                    continue;
                }

                try {
                    cycleRan = true;
                    int saved = pollSingleSource(sourceConfig);
                    totalSaved += saved;
                    totalSourcesProcessed++;
                } catch (Exception ex) {
                    log.error("Error polling source {}: {}", sourceConfig.getUrl(), ex.getMessage());
                }
            }

            log.info("Poll cycle completed: {} sources polled, {} skipped (not due), {} items saved, took {} ms",
                    totalSourcesProcessed, skippedNotDue, totalSaved, System.currentTimeMillis() - started);
            lastCompletedPollCycle = Instant.now();
        } catch (Exception ex) {
            log.error("Feed poll cycle failed - continuing", ex);
        } finally {
            inFlightCycles.decrementAndGet();
            if (cycleRan) {
                lastCompletedPollCycle = Instant.now();
            }
            log.debug("Poll cycle took {} ms", System.currentTimeMillis() - started);
        }
    }

    public int pollSingleSource(Source sourceConfig) {
        if (shuttingDown.get()) {
            return 0;
        }
        String url = sourceConfig.getUrl();
        Instant attemptAt = Instant.now();

        Optional<FeedSource> existingSource = null;
        try {
            existingSource = feedSources.findByUrl(url);
        } catch (Exception ignored) {
            existingSource = Optional.empty();
        }
        FeedSource source;
        if (existingSource != null && existingSource.isPresent()) {
            source = existingSource.get();
        } else {
            String name = sourceConfig.getName();
            if (name == null || name.isBlank()) {
                name = extractNameFromUrl(url);
            }
            source = new FeedSource(name, url);
            source.setEnabled(sourceConfig.isEnabled());
            try {
                FeedSource saved = feedSources.save(source);
                if (saved != null) {
                    source = saved;
                }
                log.info("Created new feed source: {} (id={})", name, source.getId());
            } catch (Exception e) {
                try {
                    Optional<FeedSource> found = feedSources.findByUrl(url);
                    if (found != null && found.isPresent()) {
                        source = found.get();
                    }
                } catch (Exception ignored) {
                }
            }
        }

        source.setLastAttemptAt(attemptAt);
        if (!tryClaim(source)) {
            return 0;
        }
        try {
            return processSource(source);
        } finally {
            releaseLeaseQuietly(source.getId());
        }
    }

    public int pollSingleSource(FeedSource source) {
        if (source == null || shuttingDown.get()) {
            return 0;
        }
        source.setLastAttemptAt(Instant.now());
        if (source.getId() != null && !tryClaim(source)) {
            return 0;
        }
        try {
            return processSource(source);
        } finally {
            if (source.getId() != null) {
                releaseLeaseQuietly(source.getId());
            }
        }
    }

    public int pollSource(FeedSource source) {
        return pollSingleSource(source);
    }

    public List<FeedSource> claimDueSources() {
        return claimDueSources(Instant.now());
    }

    public List<FeedSource> claimDueSources(Instant now) {
        ClaimOutcome outcome = claimDueSourcesWithStats(now, false);
        return outcome == null ? List.of() : outcome.claimed();
    }

    /**
     * Leases the sources whose cadence interval has elapsed. Sources that are
     * not due are left untouched: no lease, no attempt stamp, no health change.
     *
     * @return the claim outcome, or {@code null} when the registry claim path is
     *         unavailable and the caller should fall back to configured sources
     */
    public ClaimOutcome claimDueSourcesWithStats(Instant now, boolean firstCycle) {
        if (shuttingDown.get()) {
            return new ClaimOutcome(List.of(), 0);
        }
        List<FeedSource> all;
        try {
            all = feedSources.findAll();
        } catch (Exception ex) {
            log.debug("Source registry snapshot unavailable, falling back: {}", ex.getMessage());
            return null;
        }
        Instant leaseUntil = now.plus(leaseDuration);
        List<Long> dueIds = new ArrayList<>();
        int skippedNotDue = 0;
        for (FeedSource source : all) {
            if (source == null || source.getId() == null || !source.isEnabled()) {
                continue;
            }
            if (source.getLeaseUntil() != null && source.getLeaseUntil().isAfter(now)) {
                continue;
            }
            if (source.getNextPollAt() != null && source.getNextPollAt().isAfter(now)) {
                continue;
            }
            if (isDue(source, now, firstCycle)) {
                dueIds.add(source.getId());
            } else {
                skippedNotDue++;
            }
        }
        if (dueIds.isEmpty()) {
            return new ClaimOutcome(List.of(), skippedNotDue);
        }
        List<FeedSource> claimed;
        try {
            claimed = feedSources.claimByIds(dueIds, now, workerId, leaseUntil);
        } catch (Exception ex) {
            log.debug("Atomic claim unavailable, falling back to configured sources: {}", ex.getMessage());
            return null;
        }
        if (claimed == null) {
            claimed = List.of();
        }
        if (metrics != null) {
            for (int i = 0; i < claimed.size(); i++) {
                metrics.recordPollerLeaseClaimed();
            }
        }
        return new ClaimOutcome(claimed, skippedNotDue);
    }

    /**
     * Whether a source may be polled this cycle. The first cycle after startup
     * is always due (catch-up); afterwards the per-class cadence interval from
     * {@link PollCadence} applies.
     */
    boolean isDue(FeedSource source, Instant now, boolean firstCycle) {
        if (cadencePolicy == null) {
            return true;
        }
        return cadencePolicy.isDue(source, now, firstCycle);
    }

    private FeedSource findStoredSource(String url) {
        try {
            return feedSources.findByUrl(url).orElse(null);
        } catch (Exception ex) {
            log.debug("Source lookup failed for {}: {}", url, ex.getMessage());
            return null;
        }
    }

    // Aliases for alternative naming.
    public List<FeedSource> claimDue() {
        return claimDueSources();
    }

    public List<FeedSource> claimSources() {
        return claimDueSources();
    }

    public List<FeedSource> leaseDueSources() {
        return claimDueSources();
    }

    public List<FeedSource> pollClaimedSources() {
        List<FeedSource> claimed = claimDueSources();
        int ignored = 0;
        for (FeedSource source : claimed) {
            try {
                ignored += pollSource(source);
            } catch (Exception ex) {
                log.error("Error polling claimed source {}: {}", source.getUrl(), ex.getMessage());
            }
        }
        return claimed;
    }

    public List<FeedSource> claimAndPoll() {
        return pollClaimedSources();
    }

    public void releaseLease(FeedSource source) {
        if (source != null && source.getId() != null) {
            releaseLease(source.getId());
        }
    }

    public void releaseLease(Long sourceId) {
        if (sourceId == null) {
            return;
        }
        try {
            feedSources.releaseLease(sourceId);
        } catch (Exception ex) {
            log.debug("releaseLease failed for {}: {}", sourceId, ex.getMessage());
        }
        try {
            feedSources.releaseLease(sourceId, workerId);
        } catch (Exception ex) {
            log.debug("releaseLease(owner) failed for {}: {}", sourceId, ex.getMessage());
        }
    }

    public void clearLease(FeedSource source) {
        releaseLease(source);
    }

    public void clearLease(Long sourceId) {
        releaseLease(sourceId);
    }

    private void releaseLeaseQuietly(Long sourceId) {
        if (sourceId == null) {
            return;
        }
        try {
            feedSources.releaseLease(sourceId);
        } catch (Exception ignored) {
        }
        try {
            feedSources.releaseLease(sourceId, workerId);
        } catch (Exception ignored) {
        }
    }

    private boolean tryClaim(FeedSource source) {
        if (source == null || source.getId() == null) {
            return true;
        }
        Instant now = Instant.now();
        FeedSource target = source;
        try {
            FeedSource fresh = feedSources.findById(source.getId()).orElse(null);
            if (fresh != null) {
                target = fresh;
            }
        } catch (Exception ignored) {
        }
        if (target.getLeaseUntil() != null && target.getLeaseUntil().isAfter(now)
                && target.getLeaseOwner() != null && !target.getLeaseOwner().equals(workerId)) {
            if (metrics != null) {
                metrics.recordPollerLeaseSkipped();
            }
            return false;
        }
        if (workerId.equals(target.getLeaseOwner()) && target.getLeaseUntil() != null
                && target.getLeaseUntil().isAfter(now)) {
            return true;
        }
        try {
            target.setLeaseOwner(workerId);
            target.setLeaseUntil(now.plus(leaseDuration));
            feedSources.save(target);
            // reflect back
            source.setLeaseOwner(target.getLeaseOwner());
            source.setLeaseUntil(target.getLeaseUntil());
            if (metrics != null) {
                metrics.recordPollerLeaseClaimed();
            }
            return true;
        } catch (Exception ex) {
            log.debug("tryClaim failed for {}: {}", source.getId(), ex.getMessage());
            if (metrics != null) {
                metrics.recordPollerLeaseSkipped();
            }
            return false;
        }
    }

    private int processSource(FeedSource source) {
        if (source == null) {
            return 0;
        }
        if (source.getId() != null) {
            try {
                FeedSource fresh = feedSources.findById(source.getId()).orElse(null);
                if (fresh != null) {
                    source = fresh;
                }
            } catch (Exception ignored) {
            }
        }
        Instant attemptAt = source.getLastAttemptAt() == null ? Instant.now() : source.getLastAttemptAt();
        source.setLastAttemptAt(attemptAt);

        String currentEtag = source.getEtag();
        String currentLastModified = source.getLastModified();

        try {
            FeedFetchResult result = fetcher.fetch(source.getUrl(), currentEtag, currentLastModified);

            if (result.robotsDisallowed()) {
                log.info("Source {} disallowed by robots.txt - skipping", source.getUrl());
                recordFailure(source, "ROBOTS", "robots.txt disallowed", null);
                if (metrics != null) {
                    metrics.recordPollError();
                }
                return 0;
            }

            if (result.httpCode() == 304) {
                log.info("Source {} not modified (304) - skipping", source.getUrl());
                source = markSuccess(source, Instant.now());
                if (metrics != null) {
                    metrics.recordPollNotModified();
                }
                return 0;
            }

            if (!result.ok()) {
                log.warn("Failed to fetch {}: HTTP {}", source.getUrl(), result.httpCode());
                String errorClass = result.httpCode() == 0 ? "NETWORK" : "HTTP_" + result.httpCode();
                recordFailure(source, errorClass, "HTTP " + result.httpCode(), result.retryAfter());
                if (metrics != null) {
                    if (result.backoffRequested()) {
                        metrics.recordPollRateLimited();
                    } else {
                        metrics.recordPollError();
                    }
                }
                return 0;
            }

            List<SyndEntry> entries;
            try {
                entries = parse(result.content());
            } catch (NotFeedDocumentException e) {
                log.error("Feed {} is not a feed document: {}", source.getUrl(), e.getMessage());
                recordFailure(source, "WRONG_CONTENT", "WRONG_CONTENT: " + e.getMessage(), null);
                if (metrics != null) {
                    metrics.recordPollError();
                }
                return 0;
            } catch (Exception e) {
                log.error("Failed to parse feed from {}: {}", source.getUrl(), e.getMessage());
                recordFailure(source, "PARSE", "PARSE: " + e.getMessage(), null);
                if (metrics != null) {
                    metrics.recordPollError();
                }
                return 0;
            }

            recordFetchWindowSafely(source.getId(), entries.size());
            Instant fetchedAt = Instant.now();
            int saved = 0;
            int skipped = 0;
            for (int index = 0; index < entries.size(); index++) {
                SyndEntry entry = entries.get(index);
                try {
                    ItemIngestResult ingested = itemIngest.ingest(source, entry, fetchedAt, index);
                    if (ingested.stored()) {
                        saved++;
                    }
                } catch (ItemIngestFailure failure) {
                    skipped++;
                    if (metrics != null) {
                        metrics.recordIngestSkipped();
                    }
                    recordSkipSafely(source.getId(), failure.getGuid(), failure.getFailureClass(), source.getUrl());
                    log.warn("Skipped item {} from {}: {}", failure.getGuid(), source.getUrl(), failure.getFailureClass());
                } catch (RuntimeException e) {
                    skipped++;
                    if (metrics != null) {
                        metrics.recordIngestSkipped();
                    }
                    String guid;
                    try {
                        guid = normalizer.guidFor(entry, index);
                    } catch (RuntimeException ignored) {
                        guid = "UNKNOWN";
                    }
                    recordSkipSafely(source.getId(), guid, "INGEST_ERROR", source.getUrl());
                    log.error("Skipped item {} from {}: {}", guid, source.getUrl(), e.getMessage());
                }
            }

            if (skipped == 0) {
                source.setEtag(result.newEtag());
                source.setLastModified(result.newLastModified());
                source = feedSources.save(source);
            }

            if (saved > 0) {
                source.setLastNewItemAt(fetchedAt);
            }

            source = markSuccess(source, fetchedAt);
            if (metrics != null) {
                metrics.recordPollSuccess();
            }

            log.info("Polled {} (source id {}) -> {} items saved at {}", source.getUrl(), source.getId(), saved, fetchedAt);
            return saved;
        } catch (Exception ex) {
            log.error("Error polling source {}: {}", source.getUrl(), ex.getMessage());
            recordFailure(source, "NETWORK", ex.getMessage(), null);
            if (metrics != null) {
                metrics.recordPollError();
            }
            return 0;
        }
    }

    /**
     * Persist a failed attempt and schedule the next attempt. Consecutive
     * failures double the configured base delay, bounded by the max; a
     * server-provided Retry-After is honoured as a lower bound, still capped.
     */
    private void recordFailure(FeedSource source, String errorClass, String errorSummary, Duration retryAfter) {
        Instant now = Instant.now();
        int failures = source.getConsecutiveFailures() + 1;
        source.setConsecutiveFailures(failures);
        source.setLastErrorClass(errorClass);
        source.setLastErrorAt(now);
        source.setLastError(PoisonErrorSanitizer.sanitize(errorSummary));
        source.setNextPollAt(now.plus(backoffFor(failures, retryAfter)));
        feedSources.save(source);
    }

    /**
     * Persist a successful attempt, clearing failure, backoff, and error state.
     */
    private FeedSource markSuccess(FeedSource source, Instant successAt) {
        source.setLastSuccessAt(successAt);
        source.setLastErrorClass(null);
        source.setLastErrorAt(null);
        source.setLastError(null);
        source.setConsecutiveFailures(0);
        source.setNextPollAt(null);
        return feedSources.save(source);
    }

    private Duration backoffFor(int consecutiveFailures, Duration retryAfter) {
        long base = Math.max(1L, backoffBase.toMillis());
        long max = Math.max(base, maxBackoff.toMillis());
        long delay = base;
        int steps = Math.min(Math.max(1, consecutiveFailures), 32);
        for (int attempt = 1; attempt < steps; attempt++) {
            if (delay >= max / 2) {
                delay = max;
                break;
            }
            delay = Math.min(max, delay * 2);
        }
        if (retryAfter != null) {
            long requested = Math.min(max, Math.max(0L, retryAfter.toMillis()));
            delay = Math.max(delay, requested);
        }
        return Duration.ofMillis(Math.max(1L, Math.min(max, delay)));
    }

    private void recordFetchWindowSafely(Long sourceId, int windowSize) {
        if (fetchWindows == null) {
            return;
        }
        try {
            fetchWindows.save(new FeedFetchWindow(sourceId, Instant.now(), windowSize));
        } catch (RuntimeException ex) {
            log.warn("Failed to record fetch window for source {}: {}", sourceId, ex.getMessage());
        }
    }

    private void recordSkipSafely(Long sourceId, String guid, String failureClass, String url) {
        try {
            skipRecorder.record(sourceId, guid, failureClass, Instant.now());
        } catch (RuntimeException e) {
            log.error("Failed to record skip for item {} from {}: {}", guid, url, e.getMessage());
        }
    }

    private String extractNameFromUrl(String url) {
        try {
            java.net.URI uri = java.net.URI.create(url);
            String host = uri.getHost();
            String path = uri.getPath();

            if (host != null && path != null && !path.isBlank()) {
                String[] parts = path.split("/");
                String lastPart = parts[parts.length - 1];
                if (!lastPart.isBlank()) {
                    return host + " - " + lastPart;
                }
                return host;
            }
            return host != null ? host : url;
        } catch (Exception e) {
            return url;
        }
    }

    List<SyndEntry> parse(String content) throws Exception {
        if (content == null) {
            throw new IllegalArgumentException("content must not be null");
        }
        if (content.startsWith("\uFEFF")) {
            content = content.substring(1);
        }
        String trimmed = content.stripLeading();
        if (!trimmed.startsWith("<?xml") && !trimmed.startsWith("<rss")
                && !trimmed.startsWith("<feed") && !trimmed.startsWith("<rdf")) {
            String preview = trimmed.substring(0, Math.min(60, trimmed.length())).replaceAll("\\s+", " ");
            throw new NotFeedDocumentException("not a feed document (starts with: " + preview + ")");
        }
        SyndFeedInput input = new SyndFeedInput();
        input.setAllowDoctypes(false);
        SyndFeed feed = input.build(new StringReader(content));
        List<SyndEntry> entries = feed.getEntries();
        return entries == null ? List.of() : entries;
    }

    private static String resolveWorkerId(String configured) {
        if (configured != null && !configured.isBlank()) {
            return configured.trim();
        }
        String host = "unknown";
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception ignored) {
        }
        return host + "-" + UUID.randomUUID();
    }
}
