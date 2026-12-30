package ca.feedline.service;

import ca.feedline.config.FeedProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Server-side cache for Local, National, and World weather.
 *
 * <p>Local and National Canadian areas use Environment and Climate Change Canada
 * (ECCC) public coordinate Atom feeds ({@code weather.gc.ca/rss/weather/}).
 * World cities use MET Norway Locationforecast 2.0 ({@code api.met.no}, CC BY 4.0).
 * All sources are no-key, robots.txt-permitted, and fetched via {@link FeedFetcher}.
 * On fetch or parse failure the last good payload is retained and marked stale;
 * nothing is ever fabricated.
 */
@Service
public class WeatherService {

    private static final Logger log = LoggerFactory.getLogger(WeatherService.class);

    public static final String TIER_LOCAL = "local";
    public static final String TIER_NATIONAL = "national";
    public static final String TIER_WORLD = "world";

    private static final String ECCC_ATTRIBUTION =
            "Environment and Climate Change Canada (weather.gc.ca)";
    private static final String MET_NO_ATTRIBUTION =
            "Weather data from MET Norway (CC BY 4.0)";

    private static final ZoneId TORONTO = ZoneId.of("America/Toronto");
    private static final Locale CANADA_EN = Locale.CANADA;
    private static final DateTimeFormatter TORONTO_TS =
            DateTimeFormatter.ofPattern("EEE MMM d, yyyy, h:mm a z", CANADA_EN).withZone(TORONTO);

    private static final Pattern CURRENT_TITLE =
            Pattern.compile("^Current Conditions:\\s*(.+?),\\s*(-?\\d+(?:\\.\\d+)?)\\s*°C\\s*$");
    private static final Pattern OBSERVED_AT = Pattern.compile("Observed at:</b>\\s*([^<]+)");
    private static final Pattern WIND = Pattern.compile("<b>Wind:</b>\\s*([^<]+)");
    private static final Pattern HUMIDITY = Pattern.compile("<b>Humidity:</b>\\s*([^<]+)");
    private static final Pattern WIND_CHILL = Pattern.compile("<b>Wind Chill:</b>\\s*(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern HUMIDEX = Pattern.compile("<b>Humidex:</b>\\s*(-?\\d+(?:\\.\\d+)?)");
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

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String[] COMPASS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

    private final FeedProperties config;
    private final FeedFetcher fetcher;
    private final Clock clock;
    private final Map<String, WeatherArea> areas;
    private final ConcurrentHashMap<String, AreaCache> areaCaches = new ConcurrentHashMap<>();

    /* Ottawa's last successful contact timestamp (also supports legacy test inspection). */
    private volatile Instant lastContactedAt;

    @Autowired
    public WeatherService(FeedProperties config, FeedFetcher fetcher) {
        this(config, fetcher, Clock.systemUTC());
    }

    WeatherService(FeedProperties config, FeedFetcher fetcher, Clock clock) {
        this.config = config;
        this.fetcher = fetcher;
        this.clock = clock;
        this.areas = buildAllowlist(config);
    }

    private static Map<String, WeatherArea> buildAllowlist(FeedProperties config) {
        Map<String, WeatherArea> map = new LinkedHashMap<>();
        String ottawaUrl = config.getWeather().getSourceUrl();
        // Local (Ottawa + verified ECCC coordinate feeds in the Capital/Eastern ON region)
        addArea(map, "ottawa", "Ottawa", "ON", TIER_LOCAL, ottawaUrl, "America/Toronto");
        addArea(map, "gatineau", "Gatineau", "QC", TIER_LOCAL,
                "https://weather.gc.ca/rss/weather/45.5_-75.7_e.xml", "America/Toronto");
        addArea(map, "kingston", "Kingston", "ON", TIER_LOCAL,
                "https://weather.gc.ca/rss/weather/44.2_-76.5_e.xml", "America/Toronto");
        addArea(map, "cornwall", "Cornwall", "ON", TIER_LOCAL,
                "https://weather.gc.ca/rss/weather/45.0_-74.7_e.xml", "America/Toronto");

        // National (major Canadian cities, verified ECCC coordinate feeds)
        addArea(map, "toronto", "Toronto", "ON", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/43.7_-79.4_e.xml", "America/Toronto");
        addArea(map, "montreal", "Montreal", "QC", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/45.5_-73.6_e.xml", "America/Toronto");
        addArea(map, "vancouver", "Vancouver", "BC", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/49.3_-123.1_e.xml", "America/Vancouver");
        addArea(map, "calgary", "Calgary", "AB", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/51.0_-114.1_e.xml", "America/Edmonton");
        addArea(map, "edmonton", "Edmonton", "AB", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/53.5_-113.5_e.xml", "America/Edmonton");
        addArea(map, "winnipeg", "Winnipeg", "MB", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/49.9_-97.1_e.xml", "America/Winnipeg");
        addArea(map, "halifax", "Halifax", "NS", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/44.6_-63.6_e.xml", "America/Halifax");
        addArea(map, "stjohns", "St. John's", "NL", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/47.6_-52.7_e.xml", "America/St_Johns");

        // World (MET Norway Locationforecast 2.0 compact, <= 4 decimals, no key, robots.txt allowed)
        addArea(map, "newyork", "New York", "US", TIER_WORLD,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=40.7128&lon=-74.0060",
                "America/New_York");
        addArea(map, "london", "London", "UK", TIER_WORLD,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=51.5074&lon=-0.1278",
                "Europe/London");
        addArea(map, "paris", "Paris", "FR", TIER_WORLD,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=48.8566&lon=2.3522",
                "Europe/Paris");
        addArea(map, "tokyo", "Tokyo", "JP", TIER_WORLD,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=35.6762&lon=139.6503",
                "Asia/Tokyo");
        addArea(map, "sydney", "Sydney", "AU", TIER_WORLD,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=-33.8688&lon=151.2093",
                "Australia/Sydney");
        addArea(map, "dubai", "Dubai", "AE", TIER_WORLD,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=25.2048&lon=55.2708",
                "Asia/Dubai");
        return Map.copyOf(map);
    }

    private static void addArea(Map<String, WeatherArea> map, String id, String name, String region,
                                String tier, String sourceUrl, String zoneId) {
        map.put(id, new WeatherArea(id, name, region, tier, sourceUrl, zoneId));
    }

    /**
     * Return whether {@code areaId} is in the server allowlist.
     */
    public boolean isValidArea(String areaId) {
        return areaId != null && areas.containsKey(areaId);
    }

    /**
     * Return whether {@code tier} is one of {@code local}, {@code national}, or {@code world}.
     */
    public boolean isValidTier(String tier) {
        return TIER_LOCAL.equals(tier) || TIER_NATIONAL.equals(tier) || TIER_WORLD.equals(tier);
    }

    /**
     * Scheduled refresh of the default Ottawa weather cache (every 15 minutes).
     */
    @Scheduled(fixedDelayString = "${feed.weather.refresh:PT15M}", initialDelayString = "0")
    public void refresh() {
        refreshArea("ottawa");
    }

    /**
     * Scheduled background warmup/refresh for all other allowlisted Local,
     * National, and World areas.
     */
    @Scheduled(fixedDelayString = "${feed.weather.refresh:PT15M}", initialDelayString = "5000")
    public void refreshAllTiers() {
        for (WeatherArea area : areas.values()) {
            if (!"ottawa".equals(area.id())) {
                refreshArea(area.id());
            }
        }
    }

    /**
     * Refresh a single allowlisted area from its upstream source.
     * Failures are absorbed: the last good payload is retained and marked stale.
     */
    public void refreshArea(String areaId) {
        WeatherArea area = areas.get(areaId);
        if (area == null) {
            throw new IllegalArgumentException("Unknown weather area: " + areaId);
        }
        AreaCache cache = areaCaches.computeIfAbsent(areaId, k -> new AreaCache());
        synchronized (cache) {
            try {
                FeedFetchResult result = fetcher.fetch(area.sourceUrl(), cache.etag, cache.lastModified);
                if (result == null) {
                    throw new IllegalStateException("fetch returned null for " + area.sourceUrl());
                }
                if (result.httpCode() == 304) {
                    Instant now = clock.instant();
                    cache.lastContactedAt = now;
                    cache.lastError = null;
                    if ("ottawa".equals(areaId)) {
                        this.lastContactedAt = now;
                    }
                    log.debug("{} weather feed not modified (304)", area.name());
                    return;
                }
                if (!result.ok() || result.content() == null) {
                    throw new IllegalStateException("feed returned HTTP " + result.httpCode()
                            + " for " + result.usedUrl());
                }
                Instant now = clock.instant();
                WeatherPayload parsed = TIER_WORLD.equals(area.tier())
                        ? parseMetNorway(result.content(), ZoneId.of(area.zoneId()))
                        : parseEcccFeed(result.content());
                cache.payload = parsed;
                cache.etag = result.newEtag();
                cache.lastModified = result.newLastModified();
                cache.lastContactedAt = now;
                cache.lastError = null;
                if ("ottawa".equals(areaId)) {
                    this.lastContactedAt = now;
                }
                log.info("{} weather refreshed from {}", area.name(), result.usedUrl());
            } catch (Exception e) {
                log.warn("{} weather refresh failed; keeping last good payload: {}",
                        area.name(), e.getMessage());
                cache.lastError = e.getMessage();
            }
        }
    }

    /**
     * Current Ottawa weather response (default area).
     */
    public WeatherResponse current() {
        return current("ottawa");
    }

    /**
     * Current weather response for an allowlisted area. Never returns
     * fabricated data: when there is no last good payload, current conditions
     * and forecast are absent and {@code stale} is true.
     */
    public WeatherResponse current(String areaId) {
        WeatherArea area = areas.get(areaId);
        if (area == null) {
            throw new IllegalArgumentException("Unknown weather area: " + areaId);
        }
        AreaCache cache = areaCaches.computeIfAbsent(areaId, k -> new AreaCache());
        if (!"ottawa".equals(areaId) && cache.lastContactedAt == null && cache.lastError == null) {
            refreshArea(areaId);
        }
        return buildResponse(area, cache);
    }

    /**
     * Return all allowlisted areas/cities for a tier ({@code local},
     * {@code national}, or {@code world}).
     */
    public TierWeatherResponse tier(String tier) {
        if (!isValidTier(tier)) {
            throw new IllegalArgumentException("Unknown weather tier: " + tier);
        }
        List<AreaSummary> items = new ArrayList<>();
        for (WeatherArea area : areas.values()) {
            if (!tier.equals(area.tier())) {
                continue;
            }
            AreaCache cache = areaCaches.computeIfAbsent(area.id(), k -> new AreaCache());
            if (cache.lastContactedAt == null && cache.lastError == null) {
                refreshArea(area.id());
            }
            WeatherResponse resp = buildResponse(area, cache);
            items.add(new AreaSummary(
                    area.id(),
                    area.name(),
                    area.region(),
                    area.tier(),
                    resp.source(),
                    Boolean.TRUE.equals(resp.stale()),
                    resp.updatedAt(),
                    resp.error(),
                    resp.current(),
                    resp.today(),
                    resp.nextDays(),
                    resp.alerts(),
                    resp.alerts().size()));
        }
        String attribution = TIER_WORLD.equals(tier) ? MET_NO_ATTRIBUTION : ECCC_ATTRIBUTION;
        return new TierWeatherResponse(tier, attribution, items);
    }

    private WeatherResponse buildResponse(WeatherArea area, AreaCache cache) {
        FeedProperties.Weather wc = config.getWeather();
        Instant now = clock.instant();
        Instant contact = "ottawa".equals(area.id()) ? this.lastContactedAt : cache.lastContactedAt;
        boolean stale = contact == null
                || Duration.between(contact, now).compareTo(wc.getStaleAfter()) > 0;
        String updatedAt = contact == null ? null : TORONTO_TS.format(contact.atZone(TORONTO));
        String updatedAtIso = contact == null ? null : contact.toString();
        String locationLabel = "ottawa".equals(area.id()) ? wc.getLocation() : area.name();
        String source = feedSource(area, locationLabel);

        if (cache.payload == null) {
            return new WeatherResponse(
                    source, locationLabel, stale, null, updatedAtIso, cache.lastError,
                    null, null, List.of(), 0, List.of());
        }

        ZoneId areaZone = ZoneId.of(area.zoneId());
        String todayName = ZonedDateTime.ofInstant(now, areaZone)
                .getDayOfWeek().getDisplayName(TextStyle.FULL, CANADA_EN);
        List<WeatherDay> days = new ArrayList<>(cache.payload.days());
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
                source, locationLabel, stale, updatedAt, updatedAtIso, cache.lastError,
                cache.payload.current(), today, nextDays, dayCount, cache.payload.alerts());
    }

    private String feedSource(WeatherArea area, String locationLabel) {
        if (TIER_WORLD.equals(area.tier())) {
            return "MET Norway — " + locationLabel + " (CC BY 4.0)";
        }
        return "Environment and Climate Change Canada — " + locationLabel
                + " (weather.gc.ca public feed)";
    }

    /**
     * Parse the ECCC Atom feed into current conditions, day forecasts, and
     * active warnings/watches.
     */
    private WeatherPayload parseEcccFeed(String xml) throws Exception {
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

    /**
     * Parse MET Norway Locationforecast 2.0 compact JSON into current
     * conditions and daily high/low summaries in the city's local timezone.
     */
    private WeatherPayload parseMetNorway(String json, ZoneId cityZone) throws Exception {
        JsonNode root = JSON.readTree(json);
        JsonNode props = root.path("properties");
        JsonNode series = props.path("timeseries");
        if (!series.isArray() || series.isEmpty()) {
            throw new IllegalStateException("MET Norway timeseries missing or empty");
        }

        String updatedAtRaw = props.path("meta").path("updated_at").asText(null);
        String observedAt = null;
        if (updatedAtRaw != null) {
            Instant runInstant = Instant.parse(updatedAtRaw);
            observedAt = "MET Norway forecast (" + TORONTO_TS.format(runInstant.atZone(TORONTO)) + ")";
        }

        JsonNode first = series.get(0);
        JsonNode details = first.path("data").path("instant").path("details");
        double temp = details.path("air_temperature").asDouble(Double.NaN);
        if (Double.isNaN(temp)) {
            throw new IllegalStateException("MET Norway air_temperature missing");
        }
        String symbol = extractSymbol(first.path("data"));
        String condition = formatSymbol(symbol);
        String wind = formatMetWind(details);
        String humidity = details.has("relative_humidity")
                ? Math.round(details.path("relative_humidity").asDouble()) + " %" : null;
        FeelsLike feelsLike = computeFeelsLike(temp, details);
        WeatherCurrent current = new WeatherCurrent(
                condition, temp, feelsLike.valueC(), feelsLike.type(), observedAt, wind, humidity);

        Map<LocalDate, DayBucket> byDate = new LinkedHashMap<>();
        for (JsonNode item : series) {
            String timeStr = item.path("time").asText(null);
            if (timeStr == null) {
                continue;
            }
            ZonedDateTime localTime = Instant.parse(timeStr).atZone(cityZone);
            LocalDate date = localTime.toLocalDate();
            JsonNode d = item.path("data").path("instant").path("details");
            if (!d.has("air_temperature")) {
                continue;
            }
            double t = d.path("air_temperature").asDouble();
            String sym = extractSymbol(item.path("data"));
            DayBucket bucket = byDate.computeIfAbsent(date, k -> new DayBucket());
            bucket.update(t, localTime.getHour(), sym);
            if (byDate.size() > 5) {
                break;
            }
        }

        List<WeatherDay> days = new ArrayList<>();
        for (Map.Entry<LocalDate, DayBucket> e : byDate.entrySet()) {
            if (days.size() >= 4) {
                break;
            }
            String dayName = e.getKey().getDayOfWeek().getDisplayName(TextStyle.FULL, CANADA_EN);
            DayBucket b = e.getValue();
            days.add(new WeatherDay(
                    dayName,
                    (int) Math.round(b.maxTemp),
                    (int) Math.round(b.minTemp),
                    formatSymbol(b.representativeSymbol),
                    null));
        }

        return new WeatherPayload(current, days, List.of());
    }

    private static String extractSymbol(JsonNode dataNode) {
        String s = dataNode.path("next_1_hours").path("summary").path("symbol_code").asText(null);
        if (s != null && !s.isBlank()) {
            return s;
        }
        s = dataNode.path("next_6_hours").path("summary").path("symbol_code").asText(null);
        if (s != null && !s.isBlank()) {
            return s;
        }
        return dataNode.path("next_12_hours").path("summary").path("symbol_code").asText("cloudy");
    }

    private static String formatMetWind(JsonNode details) {
        if (!details.has("wind_speed")) {
            return null;
        }
        long kmh = Math.round(details.path("wind_speed").asDouble() * 3.6);
        if (details.has("wind_from_direction")) {
            double deg = details.path("wind_from_direction").asDouble();
            int idx = (int) Math.round(((deg % 360) + 360) % 360 / 45.0) % 8;
            return COMPASS[idx] + " " + kmh + " km/h";
        }
        return kmh + " km/h";
    }

    private static String formatSymbol(String symbolCode) {
        if (symbolCode == null || symbolCode.isBlank()) {
            return "Cloudy";
        }
        String base = symbolCode.replace("_day", "")
                .replace("_night", "")
                .replace("_polartwilight", "");
        return switch (base) {
            case "clearsky" -> "Clear";
            case "fair" -> "Mainly Clear";
            case "partlycloudy" -> "Partly Cloudy";
            case "cloudy" -> "Cloudy";
            case "fog" -> "Fog";
            case "lightrain", "lightrainshowers" -> "Light Rain";
            case "rain", "rainshowers" -> "Rain";
            case "heavyrain", "heavyrainshowers" -> "Heavy Rain";
            case "lightsnow", "lightsnowshowers" -> "Light Snow";
            case "snow", "snowshowers" -> "Snow";
            case "heavysnow", "heavysnowshowers" -> "Heavy Snow";
            case "lightsleet", "lightsleetshowers" -> "Light Sleet";
            case "sleet", "sleetshowers" -> "Sleet";
            case "heavysleet", "heavysleetshowers" -> "Heavy Sleet";
            default -> Character.toUpperCase(base.charAt(0)) + base.substring(1).replace('_', ' ');
        };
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
        FeelsLike feelsLike = parseEcccFeelsLike(summary);
        return new WeatherCurrent(
                condition, temp, feelsLike.valueC(), feelsLike.type(), observed, wind, humidity);
    }

    private FeelsLike parseEcccFeelsLike(String summary) {
        if (summary == null) {
            return FeelsLike.NONE;
        }
        String wc = firstMatch(WIND_CHILL, summary);
        if (wc != null) {
            return new FeelsLike(Double.valueOf(wc), "Wind Chill");
        }
        String hx = firstMatch(HUMIDEX, summary);
        if (hx != null) {
            return new FeelsLike(Double.valueOf(hx), "Humidex");
        }
        return FeelsLike.NONE;
    }

    /**
     * Compute feels-like temperature for sources without an explicit apparent
     * temperature field (MET Norway) using Environment Canada's standard Wind
     * Chill (T <= 10 C, wind > 4.8 km/h) and Humidex (T >= 20 C, humidex >= 25)
     * formulas. Returns absent when inputs are missing or conditions are mild.
     */
    private static FeelsLike computeFeelsLike(double tempC, JsonNode details) {
        if (tempC <= 10.0 && details.has("wind_speed")) {
            double windMs = details.path("wind_speed").asDouble(Double.NaN);
            double windKmh = windMs * 3.6;
            if (Double.isFinite(windKmh) && windKmh > 4.8) {
                double vPow = Math.pow(windKmh, 0.16);
                double wc = 13.12 + 0.6215 * tempC - 11.37 * vPow + 0.3965 * tempC * vPow;
                return new FeelsLike((double) Math.round(wc), "Wind Chill");
            }
        } else if (tempC >= 20.0 && details.has("relative_humidity")) {
            double rh = details.path("relative_humidity").asDouble(Double.NaN);
            if (Double.isFinite(rh) && rh > 0.0 && rh <= 100.0) {
                double gamma = Math.log(rh / 100.0) + (17.625 * tempC) / (243.04 + tempC);
                double dewPointC = (243.04 * gamma) / (17.625 - gamma);
                double e = 6.11 * Math.exp(5417.7530 * ((1.0 / 273.16) - (1.0 / (273.15 + dewPointC))));
                double hx = tempC + 0.5555 * (e - 10.0);
                if (hx >= 25.0 && hx > tempC) {
                    return new FeelsLike((double) Math.round(hx), "Humidex");
                }
            }
        }
        return FeelsLike.NONE;
    }

    private record FeelsLike(Double valueC, String type) {
        private static final FeelsLike NONE = new FeelsLike(null, null);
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

    private static final class AreaCache {
        volatile WeatherPayload payload;
        volatile String etag;
        volatile String lastModified;
        volatile Instant lastContactedAt;
        volatile String lastError;
    }

    private static final class DayBucket {
        double minTemp = Double.POSITIVE_INFINITY;
        double maxTemp = Double.NEGATIVE_INFINITY;
        String representativeSymbol;
        int bestHourDiff = Integer.MAX_VALUE;

        void update(double temp, int hour, String symbol) {
            if (temp < minTemp) {
                minTemp = temp;
            }
            if (temp > maxTemp) {
                maxTemp = temp;
            }
            int diff = Math.abs(hour - 12);
            if (representativeSymbol == null || diff < bestHourDiff) {
                bestHourDiff = diff;
                representativeSymbol = symbol;
            }
        }
    }

    /**
     * Allowlisted weather area/city definition.
     */
    public record WeatherArea(
            String id,
            String name,
            String region,
            String tier,
            String sourceUrl,
            String zoneId
    ) {
    }

    /**
     * Current conditions for an area.
     */
    public record WeatherCurrent(
            String condition,
            double temperatureC,
            Double feelsLikeC,
            String feelsLikeType,
            String observedAt,
            String wind,
            String humidity
    ) {
        public WeatherCurrent(String condition, double temperatureC, String observedAt,
                              String wind, String humidity) {
            this(condition, temperatureC, null, null, observedAt, wind, humidity);
        }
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

    /**
     * Summary + detail entry for a city/area inside a tier grid.
     */
    @SuppressFBWarnings(value = {"EI_EXPOSE_REP", "EI_EXPOSE_REP2"},
            justification = "Immutable list copies in response DTO")
    public record AreaSummary(
            String id,
            String name,
            String region,
            String tier,
            String source,
            boolean stale,
            String updatedAt,
            String error,
            WeatherCurrent current,
            WeatherDay today,
            List<WeatherDay> nextDays,
            List<WeatherAlert> alerts,
            int alertCount
    ) {
        public AreaSummary {
            nextDays = nextDays == null ? List.of() : List.copyOf(nextDays);
            alerts = alerts == null ? List.of() : List.copyOf(alerts);
        }
    }

    /**
     * Response written to {@code GET /api/v1/weather/tier}.
     */
    @SuppressFBWarnings(value = {"EI_EXPOSE_REP", "EI_EXPOSE_REP2"},
            justification = "Immutable list copies in response DTO")
    public record TierWeatherResponse(
            String tier,
            String attribution,
            List<AreaSummary> areas
    ) {
        public TierWeatherResponse {
            areas = areas == null ? List.of() : List.copyOf(areas);
        }
    }
}
