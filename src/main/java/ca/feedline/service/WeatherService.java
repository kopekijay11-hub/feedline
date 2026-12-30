package ca.feedline.service;

import ca.feedline.config.FeedProperties;
import com.rometools.rome.feed.synd.SyndCategory;
import com.rometools.rome.feed.synd.SyndEntry;
import com.rometools.rome.feed.synd.SyndFeed;
import com.rometools.rome.io.SyndFeedInput;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.StringReader;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Server-side cache for the Ottawa weather panel.
 *
 * <p>Fetches the Environment and Climate Change Canada public Atom feed for
 * Ottawa (no API key, no scraping) on a fixed refresh cadence. The feed is
 * robots.txt-permitted and supports conditional GET, so the shared polite
 * {@link FeedFetcher} is used. On fetch or parse failure the last good
 * payload is retained and marked stale; nothing is ever fabricated.
 */
@Service
public class WeatherService {

    private static final Logger log = LoggerFactory.getLogger(WeatherService.class);

    private static final ZoneId TORONTO = ZoneId.of("America/Toronto");
    private static final Locale CANADA_EN = Locale.CANADA;
    private static final DateTimeFormatter TORONTO_TS =
            DateTimeFormatter.ofPattern("EEE MMM d, yyyy, h:mm a z", CANADA_EN).withZone(TORONTO);

    private static final Pattern CURRENT_TITLE =
            Pattern.compile("^Current Conditions:\\s*(.+?),\\s*(-?\\d+(?:\\.\\d+)?)\\s*°C\\s*$");
    private static final Pattern OBSERVED_AT = Pattern.compile("Observed at:</b>\\s*([^<]+)");
    private static final Pattern WIND = Pattern.compile("<b>Wind:</b>\\s*([^<]+)");
    private static final Pattern HUMIDITY = Pattern.compile("<b>Humidity:</b>\\s*([^<]+)");
    private static final Pattern DAY_TITLE = Pattern.compile("^([A-Z][a-z]+)(?: night)?:\\s*(.*)$");
    private static final Pattern HIGH_MINUS = Pattern.compile("\\bHigh\\s+minus\\s+(-?\\d+(?:\\.\\d+)?)\\b");
    private static final Pattern HIGH_PLAIN = Pattern.compile("\\bHigh\\s+(-?\\d+(?:\\.\\d+)?)\\b");
    private static final Pattern LOW_MINUS = Pattern.compile("\\bLow\\s+minus\\s+(-?\\d+(?:\\.\\d+)?)\\b");
    private static final Pattern LOW_PLAIN = Pattern.compile("\\bLow\\s+(-?\\d+(?:\\.\\d+)?)\\b");
    private static final Pattern POP = Pattern.compile("\\bPOP\\s+(\\d+)%");
    private static final Pattern TAGS = Pattern.compile("<[^>]*>");
    private static final Pattern ENTITY_DEG = Pattern.compile("&deg;");
    private static final Pattern ENTITY_NBSP = Pattern.compile("&nbsp;");
    private static final Pattern ENTITY_AMP = Pattern.compile("&amp;");

    private final FeedProperties config;
    private final FeedFetcher fetcher;
    private final Clock clock;

    /* Last good payload, refreshed on every successful contact with the feed. */
    private volatile WeatherPayload payload;
    /* Validators for conditional GET. */
    private volatile String etag;
    private volatile String lastModified;
    /* Last successful contact with the upstream feed (200 or 304). */
    private volatile Instant lastContactedAt;
    /* Error message from the most recent failed refresh, if any. */
    private volatile String lastError;

    @Autowired
    public WeatherService(FeedProperties config, FeedFetcher fetcher) {
        this(config, fetcher, Clock.systemUTC());
    }

    WeatherService(FeedProperties config, FeedFetcher fetcher, Clock clock) {
        this.config = config;
        this.fetcher = fetcher;
        this.clock = clock;
    }

    /**
     * Scheduled refresh of the Ottawa weather cache (default every 15 minutes).
     * Failures are absorbed: the panel keeps showing the last good payload
     * with a stale label once {@code feed.weather.stale-after} is exceeded.
     */
    @Scheduled(fixedDelayString = "${feed.weather.refresh:PT15M}", initialDelayString = "0")
    public void refresh() {
        FeedProperties.Weather wc = config.getWeather();
        try {
            FeedFetchResult result = fetcher.fetch(wc.getSourceUrl(), etag, lastModified);
            if (result.httpCode() == 304) {
                lastContactedAt = clock.instant();
                lastError = null;
                log.info("Ottawa weather feed not modified, cache still fresh");
                return;
            }
            if (!result.ok() || result.content() == null) {
                throw new IllegalStateException("feed returned HTTP " + result.httpCode()
                        + " for " + result.usedUrl());
            }
            this.payload = parseFeed(result.content(), result.usedUrl(), clock.instant());
            this.etag = result.newEtag();
            this.lastModified = result.newLastModified();
            this.lastContactedAt = clock.instant();
            this.lastError = null;
            log.info("Ottawa weather refreshed from {}", result.usedUrl());
        } catch (Exception e) {
            log.warn("Ottawa weather refresh failed; keeping last good payload: {}", e.getMessage());
            this.lastError = e.getMessage();
        }
    }

    /**
     * Current weather response for the dashboard panel. Never returns
     * fabricated data: when there is no last good payload, current conditions
     * and forecast are absent and {@code stale} is true.
     */
    public WeatherResponse current() {
        FeedProperties.Weather wc = config.getWeather();
        Instant now = clock.instant();
        boolean stale = lastContactedAt == null
                || Duration.between(lastContactedAt, now).compareTo(wc.getStaleAfter()) > 0;
        String updatedAt = lastContactedAt == null ? null
                : TORONTO_TS.format(lastContactedAt.atZone(TORONTO));
        String updatedAtIso = lastContactedAt == null ? null : lastContactedAt.toString();

        if (payload == null) {
            return new WeatherResponse(
                    feedSource(wc), wc.getLocation(), stale, null, updatedAtIso, lastError,
                    null, null, List.of(), 0, List.of());
        }

        String todayName = ZonedDateTime.ofInstant(now, TORONTO)
                .getDayOfWeek().getDisplayName(TextStyle.FULL, CANADA_EN);
        List<WeatherDay> days = new ArrayList<>(payload.days());
        WeatherDay today = null;
        List<WeatherDay> nextDays = new ArrayList<>();
        for (WeatherDay day : days) {
            if (today == null && todayName.equals(day.day())) {
                today = day;
            } else if (nextDays.size() < 3) {
                nextDays.add(day);
            }
        }
        int dayCount = (today == null ? 0 : 1) + nextDays.size();

        return new WeatherResponse(
                feedSource(wc), wc.getLocation(), stale, updatedAt, updatedAtIso, lastError,
                payload.current(), today, nextDays, dayCount, payload.alerts());
    }

    private String feedSource(FeedProperties.Weather wc) {
        return "Environment and Climate Change Canada — " + wc.getLocation()
                + " (weather.gc.ca public feed)";
    }

    /**
     * Parse the ECCC Atom feed into current conditions, day forecasts, and
     * active warnings/watches.
     */
    private WeatherPayload parseFeed(String xml, String sourceUrl, Instant now) throws Exception {
        SyndFeed feed = new SyndFeedInput().build(new StringReader(xml));
        List<SyndEntry> entries = feed.getEntries() == null ? List.of() : feed.getEntries();

        WeatherCurrent current = null;
        List<SyndEntry> forecasts = new ArrayList<>();
        List<WeatherAlert> alerts = new ArrayList<>();

        for (SyndEntry entry : entries) {
            String term = categoryTerm(entry);
            if ("Warnings and Watches".equalsIgnoreCase(term)) {
                if (!isNoWatchesOrWarnings(entry)) {
                    alerts.add(new WeatherAlert(
                            entry.getTitle(),
                            plainText(entry.getDescription() == null ? null : entry.getDescription().getValue()),
                            instant(entry.getUpdatedDate())));
                }
            } else if ("Current Conditions".equalsIgnoreCase(term)) {
                current = parseCurrent(entry);
            } else if ("Weather Forecasts".equalsIgnoreCase(term)) {
                forecasts.add(entry);
            }
        }

        List<WeatherDay> days = buildDays(forecasts);
        return new WeatherPayload(current, days, alerts);
    }

    private String categoryTerm(SyndEntry entry) {
        if (entry.getCategories() == null || entry.getCategories().isEmpty()) {
            return null;
        }
        SyndCategory cat = entry.getCategories().iterator().next();
        return cat == null ? null : cat.getName();
    }

    private boolean isNoWatchesOrWarnings(SyndEntry entry) {
        String text = (entry.getTitle() == null ? "" : entry.getTitle()) + " "
                + (entry.getDescription() == null || entry.getDescription().getValue() == null ? ""
                : entry.getDescription().getValue());
        return text.toLowerCase(Locale.ROOT).contains("no watches or warnings in effect");
    }

    private WeatherCurrent parseCurrent(SyndEntry entry) {
        String title = entry.getTitle() == null ? "" : entry.getTitle();
        Matcher m = CURRENT_TITLE.matcher(title);
        if (!m.find()) {
            return null;
        }
        String condition = m.group(1).trim();
        double temp = Double.parseDouble(m.group(2));
        String summary = entry.getDescription() == null ? null : entry.getDescription().getValue();
        String observed = summary == null ? null : firstMatch(OBSERVED_AT, summary);
        String wind = summary == null ? null : firstMatch(WIND, summary);
        String humidity = summary == null ? null : firstMatch(HUMIDITY, summary);
        return new WeatherCurrent(condition, temp, observed, wind, humidity);
    }

    private String firstMatch(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1).trim() : null;
    }

    /**
     * Merge day/night forecast periods into day rows: high and condition from
     * the daytime entry, low from the following night entry.
     */
    private List<WeatherDay> buildDays(List<SyndEntry> forecasts) {
        List<WeatherDay> days = new ArrayList<>();
        WeatherDay open = null;
        for (SyndEntry entry : forecasts) {
            String title = entry.getTitle() == null ? "" : entry.getTitle();
            Matcher m = DAY_TITLE.matcher(title);
            if (!m.find()) {
                continue;
            }
            String label = m.group(1);
            String rest = m.group(2);
            boolean night = title.contains(" night:");
            String condition = firstSentence(rest);
            Integer high = highOf(rest);
            Integer low = lowOf(rest);
            Integer pop = popOf(rest);
            if (night) {
                if (open != null) {
                    days.add(new WeatherDay(open.day(), open.highC(), low, open.condition(), open.popPercent()));
                    open = null;
                }
            } else {
                if (open != null) {
                    days.add(open);
                }
                open = new WeatherDay(label, high, low, condition, pop);
            }
        }
        if (open != null) {
            days.add(open);
        }
        return days;
    }

    private Integer highOf(String rest) {
        Matcher m = HIGH_MINUS.matcher(rest);
        if (m.find()) {
            return -Math.abs(Double.valueOf(m.group(1)).intValue());
        }
        m = HIGH_PLAIN.matcher(rest);
        if (m.find()) {
            return Double.valueOf(m.group(1)).intValue();
        }
        return null;
    }

    private Integer lowOf(String rest) {
        Matcher m = LOW_MINUS.matcher(rest);
        if (m.find()) {
            return -Math.abs(Double.valueOf(m.group(1)).intValue());
        }
        m = LOW_PLAIN.matcher(rest);
        if (m.find()) {
            return Double.valueOf(m.group(1)).intValue();
        }
        return null;
    }

    private Integer popOf(String rest) {
        Matcher m = POP.matcher(rest);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }

    private static String firstSentence(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        int end = text.indexOf('.');
        String part = end < 0 ? text : text.substring(0, end);
        return part.trim().isEmpty() ? null : part.trim();
    }

    private static Instant instant(java.util.Date date) {
        return date == null ? null : date.toInstant();
    }

    /**
     * Strip HTML and unescape the few entities ECCC uses, so summaries are
     * safe to render as plain text.
     */
    private static String plainText(String html) {
        if (html == null) {
            return null;
        }
        String text = TAGS.matcher(html).replaceAll(" ");
        text = ENTITY_DEG.matcher(text).replaceAll("°");
        text = ENTITY_NBSP.matcher(text).replaceAll(" ");
        text = ENTITY_AMP.matcher(text).replaceAll("&");
        return collapseWhitespace(text);
    }

    private static String collapseWhitespace(String text) {
        StringBuilder out = new StringBuilder();
        boolean inSpace = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                if (!inSpace && out.length() > 0) {
                    out.append(' ');
                    inSpace = true;
                }
            } else {
                out.append(c);
                inSpace = false;
            }
        }
        return out.toString().trim();
    }

    /**
     * Current conditions for Ottawa.
     */
    public record WeatherCurrent(
            String condition,
            double temperatureC,
            String observedAt,
            String wind,
            String humidity
    ) {
    }

    /**
     * One forecast day: high/low, condition, chance of precipitation.
     */
    public record WeatherDay(
            String day,
            Integer highC,
            Integer lowC,
            String condition,
            Integer popPercent
    ) {
    }

    /**
     * An active warning or watch from the feed.
     */
    public record WeatherAlert(String title, String summary, Instant updatedAt) {
    }

    /**
     * Last good parsed payload.
     */
    private record WeatherPayload(
            WeatherCurrent current,
            List<WeatherDay> days,
            List<WeatherAlert> alerts
    ) {
    }

    /**
     * Response written to {@code GET /api/v1/weather}.
     */
    @SuppressFBWarnings(value = {"EI_EXPOSE_REP", "EI_EXPOSE_REP2"},
            justification = "Immutable list copies in response DTO")
    public record WeatherResponse(
            String source,
            String location,
            Boolean stale,
            String updatedAt,
            String updatedAtIso,
            String error,
            WeatherCurrent current,
            WeatherDay today,
            List<WeatherDay> nextDays,
            int dayCount,
            List<WeatherAlert> alerts
    ) {
        public WeatherResponse {
            nextDays = nextDays == null ? List.of() : List.copyOf(nextDays);
            alerts = alerts == null ? List.of() : List.copyOf(alerts);
        }
    }
}
