package ca.feedline.service;

import com.rometools.rome.io.FeedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpHeaders;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches feeds with polite behavior: conditional GET, per-host intervals,
 * retries, timeouts, body size limits, and robots.txt checking.
 *
 * <p>Key features:
 * <ul>
 *   <li>User-Agent: Feedline/0.1 (+<feedline.user-agent-url>)</li>
 *   <li>Conditional GET: sends If-None-Match / If-Modified-Since from stored validators</li>
 *   <li>Per-host politeness: minimum interval between requests to the same origin</li>
 *   <li>Timeouts: connect 5s, read 15s (configurable)</li>
 *   <li>Body cap: maximum response body size (configurable, default 5MB)</li>
 *   <li>Retry: network errors and HTTP 5xx only, max 3 attempts, exponential backoff</li>
 *   <li>Redirects: follow at most {@code feed.max-redirects} hops</li>
 *   <li>robots.txt: checked before fetching, cached per origin</li>
 * </ul>
 */
public class FeedFetcher {

    private static final Logger log = LoggerFactory.getLogger(FeedFetcher.class);

    private static final String USER_AGENT_PREFIX = "Feedline/0.1";

    private static final int ERROR_DRAIN_BYTES = 8192;

    private static final Duration MAX_RETRY_AFTER = Duration.ofHours(1);

    private static final List<String> ACCEPT = List.of(
            "application/rss+xml, application/xml, application/atom+xml, text/xml, */*");

    private static final Pattern CHARSET_PATTERN = Pattern.compile("charset\\s*=\\s*\"?([a-z0-9._+-]+)\"?");
    private static final Pattern XML_ENCODING_PATTERN = Pattern.compile("encoding\\s*=\\s*[\"']([^\"']+)[\"']");

    private final FeedFetchConfig config;
    private final FeedHttpClient httpClient;
    private final RobotsTxtParser robotsParser;
    private final Sleeper sleeper;
    private final Clock clock;
    private final UrlSafety urlSafety;
    private final FeedlineMetrics metrics;

    // Track last request time per origin for politeness
    private final Map<String, Instant> lastRequestTime = new HashMap<>();

    public FeedFetcher(FeedFetchConfig config) {
        this(config, new RobotsTxtParser(config), Sleeper.REAL, Clock.systemUTC());
    }

    public FeedFetcher(FeedFetchConfig config, RobotsTxtParser robotsParser, Sleeper sleeper, Clock clock) {
        this(config, new FeedHttpClient(config), robotsParser, sleeper, clock, null);
    }

    public FeedFetcher(FeedFetchConfig config, RobotsTxtParser robotsParser, Sleeper sleeper, Clock clock,
                       FeedlineMetrics metrics) {
        this(config, new FeedHttpClient(config), robotsParser, sleeper, clock, metrics);
    }

    FeedFetcher(FeedFetchConfig config, FeedHttpClient httpClient, RobotsTxtParser robotsParser,
                Sleeper sleeper, Clock clock) {
        this(config, httpClient, robotsParser, sleeper, clock, null);
    }

    FeedFetcher(FeedFetchConfig config, FeedHttpClient httpClient, RobotsTxtParser robotsParser,
                Sleeper sleeper, Clock clock, FeedlineMetrics metrics) {
        this.config = config;
        this.httpClient = httpClient;
        this.robotsParser = robotsParser;
        this.sleeper = sleeper;
        this.clock = clock;
        this.urlSafety = new UrlSafety(config.allowLoopback());
        this.metrics = metrics;
    }

    /**
     * Fetch a feed with all polite behavior.
     *
     * @param url the feed URL
     * @param etag the stored ETag (may be null)
     * @param lastModified the stored Last-Modified (may be null)
     * @return the fetch result
     */
    public FeedFetchResult fetch(String url, String etag, String lastModified) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            log.warn("Invalid URL {}: {}", url, e.getMessage());
            recordFetchMetrics("error", 0);
            return FeedFetchResult.failure(0, url);
        }
        try {
            urlSafety.validate(uri);
        } catch (UrlSafety.UnsafeUrlException e) {
            log.warn("Unsafe feed URL {}: {}", url, e.getMessage());
            recordFetchMetrics("error", 0);
            return FeedFetchResult.failure(0, url);
        }
        String origin = FeedFetchConfig.originOf(uri);

        if (origin == null) {
            log.error("Invalid URL: {}", url);
            recordFetchMetrics("error", 0);
            return FeedFetchResult.failure(0, url);
        }

        // Check robots.txt
        if (!checkRobotsAllowed(origin, uri.getPath())) {
            log.info("Feed {} disallowed by robots.txt for generic agent", url);
            recordFetchMetrics("error", 0);
            return FeedFetchResult.robotsDisallowed(url);
        }

        // Check per-host interval
        enforcePerHostInterval(origin);

        // Fetch with retries
        long started = System.nanoTime();
        FeedFetchResult result = fetchWithRetry(uri, etag, lastModified, 0);
        recordFetchMetrics(result, started);
        return result;
    }

    /**
     * Outcome of a binary fetch (such as a radar GIF).
     */
    public record BinaryFetchResult(int httpCode, byte[] content, String usedUrl, String contentType) {
        public BinaryFetchResult {
            content = content == null ? null : content.clone();
        }

        @Override
        public byte[] content() {
            return content == null ? null : content.clone();
        }

        public boolean ok() {
            return httpCode >= 200 && httpCode < 300 && content != null;
        }
    }

    /**
     * Fetch binary content (e.g., radar imagery) while enforcing URL safety,
     * robots.txt, and per-host politeness.
     */
    public BinaryFetchResult fetchBytes(String url) {
        URI uri;
        try {
            uri = URI.create(url);
            urlSafety.validate(uri);
        } catch (IllegalArgumentException | UrlSafety.UnsafeUrlException e) {
            log.warn("Unsafe or invalid binary URL {}: {}", url, e.getMessage());
            return new BinaryFetchResult(0, null, url, null);
        }
        String origin = FeedFetchConfig.originOf(uri);
        if (origin == null || !checkRobotsAllowed(origin, uri.getPath())) {
            log.info("Binary fetch {} disallowed by robots.txt or invalid origin", url);
            return new BinaryFetchResult(0, null, url, null);
        }
        enforcePerHostInterval(origin);
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(uri)
                    .timeout(config.readTimeout())
                    .header("User-Agent", buildUserAgent())
                    .header("Accept", "image/gif, image/png, */*")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = httpClient.send(request, this::checkRobotsForHop);
            int statusCode = response.statusCode();
            try (InputStream body = response.body()) {
                if (statusCode >= 200 && statusCode < 300) {
                    java.util.Optional<byte[]> bytes = readBodyBytesWithLimit(body,
                            response.headers().firstValue("Content-Encoding").orElse(null));
                    if (bytes.isEmpty()) {
                        return new BinaryFetchResult(413, null, uri.toString(), null);
                    }
                    String contentType = response.headers().firstValue("Content-Type").orElse(null);
                    return new BinaryFetchResult(statusCode, bytes.get(), uri.toString(), contentType);
                }
                drainBounded(body);
                return new BinaryFetchResult(statusCode, null, uri.toString(), null);
            }
        } catch (RobotsDisallowedException e) {
            log.info("Binary fetch {} disallowed by robots.txt during fetch", uri);
            return new BinaryFetchResult(0, null, uri.toString(), null);
        } catch (Exception e) {
            log.warn("Binary fetch failed for {}: {}", uri, e.getMessage());
            return new BinaryFetchResult(0, null, uri.toString(), null);
        }
    }

    private boolean checkRobotsAllowed(String origin, String path) {
        try {
            RobotsTxtParser.RobotsRules rules = robotsParser.getRules(origin);
            if (rules == null) {
                log.warn("Unable to fetch robots.txt for {}, disallowing", origin);
                return false;
            }
            return rules.isAllowed(path);
        } catch (Exception e) {
            log.warn("Error checking robots.txt for {}: {}", origin, e.getMessage());
            return false;
        }
    }

    private void enforcePerHostInterval(String origin) {
        long wait;
        synchronized (lastRequestTime) {
            Instant last = lastRequestTime.get(origin);
            wait = 0;
            if (last != null) {
                long elapsed = Duration.between(last, clock.instant()).toMillis();
                long required = config.perHostInterval().toMillis();
                if (elapsed < required) {
                    wait = required - elapsed;
                }
            }
            lastRequestTime.put(origin, clock.instant());
        }
        if (wait > 0) {
            log.debug("Waiting {}ms for per-host interval to {}", wait, origin);
            try {
                sleeper.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("Interrupted while waiting for per-host interval");
            }
        }
    }

    private FeedFetchResult fetchWithRetry(URI uri, String etag, String lastModified, int attempt) {
        return fetchWithRetry(uri, etag, lastModified, attempt, null);
    }

    private FeedFetchResult fetchWithRetry(URI uri, String etag, String lastModified, int attempt,
                                           Duration retryAfterHint) {
        try {
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(uri)
                    .timeout(config.readTimeout())
                    .header("User-Agent", buildUserAgent())
                    .header("Accept", String.join(", ", ACCEPT));

            if (etag != null && !etag.isBlank()) {
                requestBuilder.header("If-None-Match", etag);
            }
            if (lastModified != null && !lastModified.isBlank()) {
                requestBuilder.header("If-Modified-Since", lastModified);
            }

            HttpRequest request = requestBuilder.build();
            HttpResponse<InputStream> response = httpClient.send(request, this::checkRobotsForHop);
            int statusCode = response.statusCode();
            Duration responseRetryAfter = retryAfter(response.headers());
            Duration retryAfter = maxDuration(retryAfterHint, responseRetryAfter);
            boolean retryAfterSleep = false;
            FeedFetchResult result;

            try (InputStream body = response.body()) {
                if (statusCode == 304) {
                    log.info("Feed {} not modified (304)", uri);
                    drainBounded(body);
                    result = FeedFetchResult.notModified(uri.toString());
                } else if (statusCode == 429) {
                    log.warn("Feed {} rate limited with HTTP 429 - backing off (Retry-After={})",
                            uri, retryAfter);
                    drainBounded(body);
                    result = FeedFetchResult.failure(statusCode, uri.toString(), retryAfter);
                } else if (statusCode >= 400 && statusCode < 500) {
                    log.warn("Feed {} returned HTTP {} - not retrying", uri, statusCode);
                    drainBounded(body);
                    result = FeedFetchResult.failure(statusCode, uri.toString());
                } else if (statusCode >= 500 && statusCode < 600) {
                    drainBounded(body);
                    if (attempt < config.maxRetries()) {
                        retryAfterSleep = true;
                        result = null;
                    } else {
                        log.error("Feed {} returned HTTP {} after {} retries - giving up",
                                uri, statusCode, config.maxRetries());
                        result = FeedFetchResult.failure(statusCode, uri.toString(), retryAfter);
                    }
                } else if (statusCode >= 200 && statusCode < 300) {
                    String bodyText = readBodyWithLimit(body,
                            response.headers().firstValue("Content-Type").orElse(null),
                            response.headers().firstValue("Content-Encoding").orElse(null));
                    if (bodyText == null) {
                        log.warn("Feed {} body exceeds maximum size of {} bytes", uri, config.maxBodyBytes());
                        result = FeedFetchResult.failure(413, uri.toString());
                    } else {
                        String newEtag = response.headers().firstValue("ETag").orElse(null);
                        String newLastModified = response.headers().firstValue("Last-Modified").orElse(null);
                        result = new FeedFetchResult(statusCode, bodyText, uri.toString(),
                                newEtag, newLastModified);
                    }
                } else {
                    drainBounded(body);
                    result = FeedFetchResult.failure(statusCode, uri.toString());
                }
            }

            if (retryAfterSleep) {
                long backoff = calculateBackoff(attempt);
                log.warn("Feed {} returned HTTP {}, retrying in {}ms (attempt {}/{})",
                        uri, statusCode, backoff, attempt + 1, config.maxRetries());
                try {
                    sleeper.sleep(backoff);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return FeedFetchResult.failure(statusCode, uri.toString(), retryAfter);
                }
                return fetchWithRetry(uri, etag, lastModified, attempt + 1, retryAfter);
            }
            return result;

        } catch (RobotsDisallowedException e) {
            log.info("Feed {} disallowed by robots.txt during fetch", uri);
            return FeedFetchResult.robotsDisallowed(uri.toString());
        } catch (UrlSafety.UnsafeUrlException e) {
            log.warn("Unsafe URL while fetching {}: {}", uri, e.getMessage());
            return FeedFetchResult.failure(0, uri.toString());
        } catch (Exception e) {
            log.debug("Error fetching {}: {}", uri, e.getMessage());
            if (attempt < config.maxRetries()) {
                long backoff = calculateBackoff(attempt);
                log.warn("Network error for {}, retrying in {}ms (attempt {}/{})",
                        uri, backoff, attempt + 1, config.maxRetries());
                try {
                    sleeper.sleep(backoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return FeedFetchResult.failure(0, uri.toString());
                }
                return fetchWithRetry(uri, etag, lastModified, attempt + 1, retryAfterHint);
            }
            log.error("Network error for {} after {} retries - giving up", uri, config.maxRetries());
            return FeedFetchResult.failure(0, uri.toString());
        }
    }

    /**
     * Parse a bounded {@code Retry-After} header. Supports both delta-seconds
     * and HTTP-date forms. Values are clamped to {@link #MAX_RETRY_AFTER} so a
     * hostile or misconfigured origin cannot push the poller into a multi-day
     * sleep.
     */
    private Duration retryAfter(HttpHeaders headers) {
        if (headers == null) {
            return null;
        }
        Optional<String> raw = headers.firstValue("Retry-After");
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String value = raw.get().trim();
        if (value.isEmpty()) {
            return null;
        }
        try {
            long seconds = Long.parseLong(value);
            long bounded = Math.max(0L, Math.min(seconds, MAX_RETRY_AFTER.getSeconds()));
            return Duration.ofSeconds(bounded);
        } catch (NumberFormatException ignored) {
            // Fall through to HTTP-date parsing.
        }
        try {
            Instant when = Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(value));
            Duration wait = Duration.between(clock.instant(), when);
            if (wait.isNegative()) {
                return Duration.ZERO;
            }
            return wait.compareTo(MAX_RETRY_AFTER) > 0 ? MAX_RETRY_AFTER : wait;
        } catch (RuntimeException ignored) {
            log.debug("Ignoring unparseable Retry-After value");
            return null;
        }
    }

    private static Duration maxDuration(Duration left, Duration right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return left.compareTo(right) >= 0 ? left : right;
    }

    private String buildUserAgent() {
        return USER_AGENT_PREFIX + " (+" + config.userAgent() + ")";
    }

    private long calculateBackoff(int attempt) {
        // Exponential backoff: 100ms * 2^attempt
        return 100L * (1L << attempt);
    }

    private String readBodyWithLimit(InputStream body, String contentType, String contentEncoding) {
        java.util.Optional<byte[]> bytes = readBodyBytesWithLimit(body, contentEncoding);
        return bytes.map(b -> new String(b, charsetOf(contentType, b))).orElse(null);
    }

    private java.util.Optional<byte[]> readBodyBytesWithLimit(InputStream body, String contentEncoding) {
        if (body == null) {
            return java.util.Optional.of(new byte[0]);
        }
        InputStream source = body;
        if (contentEncoding != null) {
            String enc = contentEncoding.toLowerCase(java.util.Locale.ROOT).trim();
            try {
                if (enc.contains("gzip")) {
                    source = new java.util.zip.GZIPInputStream(body);
                } else if (enc.contains("deflate")) {
                    source = new java.util.zip.InflaterInputStream(body);
                }
            } catch (IOException e) {
                log.error("Error opening decompressed response body: {}", e.getMessage());
                return java.util.Optional.empty();
            }
        }
        try {
            byte[] buffer = new byte[8192];
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            long totalRead = 0;
            int read;

            while ((read = source.read(buffer)) != -1) {
                totalRead += read;
                if (totalRead > config.maxBodyBytes()) {
                    log.warn("Body exceeds maximum size of {} bytes, aborting", config.maxBodyBytes());
                    return java.util.Optional.empty();
                }
                output.write(buffer, 0, read);
            }
            return java.util.Optional.of(output.toByteArray());
        } catch (IOException e) {
            log.error("Error reading response body: {}", e.getMessage());
            return java.util.Optional.empty();
        } finally {
            if (source != body) {
                try {
                    source.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static Charset charsetOf(String contentType, byte[] bytes) {
        if (contentType != null) {
            Matcher matcher = CHARSET_PATTERN.matcher(contentType.toLowerCase(Locale.ROOT));
            if (matcher.find()) {
                Charset charset = safeCharset(matcher.group(1));
                if (charset != null) {
                    return charset;
                }
            }
        }
        String head = new String(bytes, 0, Math.min(bytes.length, 256), StandardCharsets.ISO_8859_1);
        Matcher matcher = XML_ENCODING_PATTERN.matcher(head);
        if (matcher.find()) {
            Charset charset = safeCharset(matcher.group(1));
            if (charset != null) {
                return charset;
            }
        }
        return StandardCharsets.UTF_8;
    }

    private static Charset safeCharset(String name) {
        try {
            return Charset.forName(name);
        } catch (IllegalCharsetNameException | UnsupportedCharsetException e) {
            log.warn("Ignoring unsupported response charset {}: {}", name, e.getMessage());
            return null;
        }
    }

    private void drainBounded(InputStream body) {
        if (body == null) {
            return;
        }
        try {
            int limit = (int) Math.min(config.maxBodyBytes(), ERROR_DRAIN_BYTES);
            byte[] buffer = new byte[8192];
            int remaining = limit;
            while (remaining > 0) {
                int read = body.read(buffer, 0, Math.min(buffer.length, remaining));
                if (read < 0) {
                    break;
                }
                remaining -= read;
            }
        } catch (IOException e) {
            log.debug("Error draining response body: {}", e.getMessage());
        }
    }

    private void checkRobotsForHop(URI uri) throws IOException {
        String origin = FeedFetchConfig.originOf(uri);
        String path = uri.getPath() == null || uri.getPath().isEmpty() ? "/" : uri.getPath();
        if (origin == null || !checkRobotsAllowed(origin, path)) {
            throw new RobotsDisallowedException(uri.toString());
        }
    }


    private void recordFetchMetrics(FeedFetchResult result, long startedNanos) {
        long elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L;
        String outcome;
        if (result == null) {
            outcome = "error";
        } else if (result.httpCode() == 304) {
            outcome = "not_modified";
        } else if (result.ok()) {
            outcome = "ok";
        } else if (result.backoffRequested()) {
            outcome = "rate_limited";
        } else {
            outcome = "error";
        }
        if (metrics != null) {
            metrics.recordFetchRequest(outcome);
            metrics.recordFetchDuration(elapsedMs);
        }
    }

    private void recordFetchMetrics(String outcome, long elapsedMs) {
        if (metrics != null) {
            metrics.recordFetchRequest(outcome);
            metrics.recordFetchDuration(elapsedMs);
        }
    }

    /**
     * Clear the per-host interval tracking (useful for testing).
     */
    void clearLastRequestTime() {
        lastRequestTime.clear();
    }

    /**
     * Get the robots parser (for testing).
     */
    RobotsTxtParser getRobotsParser() {
        return robotsParser;
    }

    private static final class RobotsDisallowedException extends IOException {
        private static final long serialVersionUID = 1L;

        RobotsDisallowedException(String uri) {
            super("robots.txt disallowed " + uri);
        }
    }
}
