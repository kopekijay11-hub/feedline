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
 * Server-side cache for Local, National, and World weather plus ECCC radar.
 *
 * <p>Local and National Canadian areas use Environment and Climate Change Canada
 * (ECCC) public coordinate Atom feeds ({@code weather.gc.ca/rss/weather/}).
 * World cities use MET Norway Locationforecast 2.0 ({@code api.met.no}, CC BY 4.0).
 * Radar imagery uses ECCC MSC Datamart ({@code dd.weather.gc.ca/today/radar/CAPPI/GIF/},
 * Open Government Licence – Canada). All sources are no-key, robots.txt-permitted,
 * and fetched via {@link FeedFetcher}. On fetch or parse failure the last good
 * payload is retained and marked stale; nothing is ever fabricated.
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
    private static final String RADAR_ATTRIBUTION =
            "Radar: Environment and Climate Change Canada (Open Government Licence – Canada)";
    private static final String RADAR_BASE_URL =
            "https://dd.weather.gc.ca/today/radar/CAPPI/GIF/";
    private static final Duration RADAR_TTL = Duration.ofMinutes(5);
    private static final Duration RADAR_STALE_AFTER = Duration.ofMinutes(20);

    private static final ZoneId TORONTO = ZoneId.of("America/Toronto");
    private static final Locale CANADA_EN = Locale.CANADA;
    private static final DateTimeFormatter TORONTO_TS =
            DateTimeFormatter.ofPattern("EEE MMM d, yyyy, h:mm a z", CANADA_EN).withZone(TORONTO);
    private static final DateTimeFormatter TORONTO_HHMM =
            DateTimeFormatter.ofPattern("HH:mm", CANADA_EN).withZone(TORONTO);
    private static final DateTimeFormatter RADAR_FILE_TS =
            DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.ROOT);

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

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String[] COMPASS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

    private final FeedProperties config;
    private final FeedFetcher fetcher;
    private final Clock clock;
    private final Map<String, WeatherArea> areas;
    private final ConcurrentHashMap<String, AreaCache> areaCaches = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, RadarCache> radarCaches = new ConcurrentHashMap<>();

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
        addArea(map, "ottawa", "Ottawa", "ON", TIER_LOCAL, ottawaUrl, "CASFT", "America/Toronto");
        addArea(map, "gatineau", "Gatineau", "QC", TIER_LOCAL,
                "https://weather.gc.ca/rss/weather/45.5_-75.7_e.xml", "CASFT", "America/Toronto");
        addArea(map, "kingston", "Kingston", "ON", TIER_LOCAL,
                "https://weather.gc.ca/rss/weather/44.2_-76.5_e.xml", "CASFT", "America/Toronto");
        addArea(map, "cornwall", "Cornwall", "ON", TIER_LOCAL,
                "https://weather.gc.ca/rss/weather/45.0_-74.7_e.xml", "CASFT", "America/Toronto");

        // National (major Canadian cities, verified ECCC coordinate feeds + ECCC radar stations)
        addArea(map, "toronto", "Toronto", "ON", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/43.7_-79.4_e.xml", "CASKR", "America/Toronto");
        addArea(map, "montreal", "Montreal", "QC", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/45.5_-73.6_e.xml", "CASBV", "America/Toronto");
        addArea(map, "vancouver", "Vancouver", "BC", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/49.3_-123.1_e.xml", "CASAG", "America/Vancouver");
        addArea(map, "calgary", "Calgary", "AB", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/51.0_-114.1_e.xml", "CASSM", "America/Edmonton");
        addArea(map, "edmonton", "Edmonton", "AB", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/53.5_-113.5_e.xml", "CASCV", "America/Edmonton");
        addArea(map, "winnipeg", "Winnipeg", "MB", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/49.9_-97.1_e.xml", "CASWL", "America/Winnipeg");
        addArea(map, "halifax", "Halifax", "NS", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/44.6_-63.6_e.xml", "CASGO", "America/Halifax");
        addArea(map, "stjohns", "St. John's", "NL", TIER_NATIONAL,
                "https://weather.gc.ca/rss/weather/47.6_-52.7_e.xml", "CASHR", "America/St_Johns");

        // World (MET Norway Locationforecast 2.0 compact, <= 4 decimals, no key, robots.txt allowed)
        addArea(map, "newyork", "New York", "US", TIER_WORLD,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=40.7128&lon=-74.0060",
                null, "America/New_York");
        addArea(map, "london", "London", "UK", TIER_WORLD,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=51.5074&lon=-0.1278",
                null, "Europe/London");
        addArea(map, "paris", "Paris", "FR", TIER_WORLD,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=48.8566&lon=2.3522",
                null, "Europe/Paris");
        addArea(map, "tokyo", "Tokyo", "JP", TIER_WORLD,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=35.6762&lon=139.6503",
                null, "Asia/Tokyo");
        addArea(map, "sydney", "Sydney", "AU", TIER_WORLD,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=-33.8688&lon=151.2093",
                null, "Australia/Sydney");
        addArea(map, "dubai", "Dubai", "AE", TIER_WORLD,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=25.2048&lon=55.2708",
                null, "Asia/Dubai");
        return Map.copyOf(map);
    }

    private static void addArea(Map<String, WeatherArea> map, String id, String name, String region,
                                String tier, String sourceUrl, String radarStation, String zoneId) {
        map.put(id, new WeatherArea(id, name, region, tier, sourceUrl, radarStation, zoneId));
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
     * Return whether {@code areaId} is a Canadian area with ECCC radar coverage.
     */
    public boolean hasRadar(String areaId) {
        WeatherArea area = areaId == null ? null : areas.get(areaId);
        return area != null && area.radarStation() != null;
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
                    area.radarStation(),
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
        String radarScope = TIER_WORLD.equals(tier)
                ? "Radar coverage: ECCC radar covers Local and National (Canadian) areas; world radar is not shown."
                : RADAR_ATTRIBUTION;
        return new TierWeatherResponse(tier, attribution, radarScope, items);
    }

    /**
     * Return latest radar metadata for a Canadian area, refreshing if missing or
     * older than {@link #RADAR_TTL}.
     */
    public RadarResponse radar(String areaId) {
        WeatherArea area = areas.get(areaId);
        if (area == null || area.radarStation() == null) {
            throw new IllegalArgumentException("No radar for area: " + areaId);
        }
        RadarCache cache = ensureRadar(area.radarStation());
        return toRadarResponse(area, cache);
    }

    /**
     * Return cached radar GIF bytes for a Canadian area, refreshing if missing.
     */
    public RadarImage radarImage(String areaId) {
        WeatherArea area = areas.get(areaId);
        if (area == null || area.radarStation() == null) {
            throw new IllegalArgumentException("No radar for area: " + areaId);
        }
        RadarCache cache = ensureRadar(area.radarStation());
        return cache.image;
    }

    /**
     * Refresh radar for a specific ECCC station (e.g. {@code CASFT}).
     */
    public void refreshRadarStation(String station) {
        RadarCache cache = radarCaches.computeIfAbsent(station, k -> new RadarCache());
        synchronized (cache) {
            try {
                String dirUrl = RADAR_BASE_URL + station + "/";
                FeedFetchResult dirResult = fetcher.fetch(dirUrl, null, null);
                if (dirResult == null || !dirResult.ok() || dirResult.content() == null) {
                    int code = dirResult == null ? 0 : dirResult.httpCode();
                    throw new IllegalStateException("radar index HTTP " + code + " for " + dirUrl);
                }
                RadarFile latest = findLatestRadarFile(dirResult.content(), station);
                if (latest == null) {
                    throw new IllegalStateException("no radar frames listed for " + station);
                }
                if (latest.filename().equals(cache.filename) && cache.image != null) {
                    cache.lastFetchedAt = clock.instant();
                    cache.lastError = null;
                    return;
                }
                FeedFetcher.BinaryFetchResult imgResult = fetcher.fetchBytes(dirUrl + latest.filename());
                if (!imgResult.ok()) {
                    throw new IllegalStateException("radar GIF HTTP " + imgResult.httpCode()
                            + " for " + latest.filename());
                }
                String contentType = imgResult.contentType() == null ? "image/gif" : imgResult.contentType();
                cache.filename = latest.filename();
                cache.frameTimestamp = latest.timestamp();
                cache.image = new RadarImage(imgResult.content(), contentType, latest.timestamp());
                cache.lastFetchedAt = clock.instant();
                cache.lastError = null;
                log.info("Radar {} refreshed ({})", station, latest.filename());
            } catch (Exception e) {
                log.warn("Radar {} refresh failed: {}", station, e.getMessage());
                cache.lastError = e.getMessage();
            }
        }
    }

    private RadarCache ensureRadar(String station) {
        RadarCache cache = radarCaches.computeIfAbsent(station, k -> new RadarCache());
        Instant now = clock.instant();
        if (cache.lastFetchedAt == null
                || Duration.between(cache.lastFetchedAt, now).compareTo(RADAR_TTL) > 0) {
            refreshRadarStation(station);
        }
        return cache;
    }

    private RadarResponse toRadarResponse(WeatherArea area, RadarCache cache) {
        Instant now = clock.instant();
        boolean available = cache.image != null && cache.frameTimestamp != null;
        boolean stale = !available || Duration.between(cache.frameTimestamp, now).compareTo(RADAR_STALE_AFTER) > 0;
        String tsTor = cache.frameTimestamp == null ? null : TORONTO_HHMM.format(cache.frameTimestamp);
        String tsIso = cache.frameTimestamp == null ? null : cache.frameTimestamp.toString();
        String imgUrl = available ? "/api/v1/weather/radar/image?area=" + area.id() : null;
        return new RadarResponse(
                area.id(),
                area.name(),
                area.radarStation(),
                available,
                stale,
                tsTor,
                tsIso,
                imgUrl,
                RADAR_ATTRIBUTION,
                cache.lastError);
    }

    static RadarFile findLatestRadarFile(String html, String station) {
        Pattern p = Pattern.compile("([0-9]{12})_" + Pattern.quote(station) + "_CAPPI_1\\.5_RAIN\\.gif");
        Matcher m = p.matcher(html);
        String bestTs = null;
        String bestFile = null;
        while (m.find()) {
            String ts = m.group(1);
            if (bestTs == null || ts.compareTo(bestTs) > 0) {
                bestTs = ts;
                bestFile = m.group(0);
            }
        }
        if (bestFile == null) {
            return null;
        }
        Instant instant = LocalDateTime.parse(bestTs, RADAR_FILE_TS).toInstant(ZoneOffset.UTC);
        return new RadarFile(bestFile, instant);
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
        WeatherCurrent current = new WeatherCurrent(condition, temp, observedAt, wind, humidity);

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

    private static final class RadarCache {
        volatile String filename;
        volatile Instant frameTimestamp;
        volatile RadarImage image;
        volatile Instant lastFetchedAt;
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

    record RadarFile(String filename, Instant timestamp) {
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
            String radarStation,
            String zoneId
    ) {
    }

    /**
     * Current conditions for an area.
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
            String radarStation,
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
            String radarScope,
            List<AreaSummary> areas
    ) {
        public TierWeatherResponse {
            areas = areas == null ? List.of() : List.copyOf(areas);
        }
    }

    /**
     * Response written to {@code GET /api/v1/weather/radar}.
     */
    public record RadarResponse(
            String area,
            String location,
            String station,
            boolean available,
            boolean stale,
            String timestampTor,
            String timestampIso,
            String imageUrl,
            String attribution,
            String error
    ) {
    }

    /**
     * Cached radar GIF payload.
     */
    public record RadarImage(byte[] bytes, String contentType, Instant timestamp) {
        public RadarImage {
            bytes = bytes == null ? null : bytes.clone();
        }

        @Override
        public byte[] bytes() {
            return bytes == null ? null : bytes.clone();
        }
    }
}
