package ca.feedline.service;

import ca.feedline.config.FeedProperties;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Hermetic tests for the Ottawa weather server-side cache: recorded feed
 * fixture only, no live network, no database.
 */
class WeatherServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-30T06:00:00Z"); // 01:00 EST Wednesday
    private static final String WEATHER_URL = "https://weather.gc.ca/rss/weather/45.4_-75.7_e.xml";

    private static String fixture(String name) throws Exception {
        return Files.readString(Path.of("src/test/resources/weather/" + name), StandardCharsets.UTF_8);
    }

    private static FeedFetchResult ok(String xml, String etag) {
        return new FeedFetchResult(200, xml, WEATHER_URL, etag, "Wed, 30 Dec 2026 06:32:10 GMT");
    }

    private WeatherService serviceWith(FeedFetcher fetcher, Clock clock) {
        return new WeatherService(new FeedProperties(), fetcher, clock);
    }

    @Test
    void recordedEcciFeedParsesIntoCurrentConditionsTodayAndNextDays() throws Exception {
        FeedFetcher fetcher = mock(FeedFetcher.class);
        when(fetcher.fetch(eq(WEATHER_URL), isNull(), isNull())).thenReturn(
                ok(fixture("ottawa-atom-fixture.xml"), "W/\"etag-1\""));
        WeatherService service = serviceWith(fetcher, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        service.refresh();

        WeatherService.WeatherResponse w = service.current();
        assertThat(w.stale()).isFalse();
        assertThat(w.source()).startsWith("Environment and Climate Change Canada — Ottawa");
        assertThat(w.updatedAt()).isNotNull();
        assertThat(w.error()).isNull();

        WeatherService.WeatherCurrent c = w.current();
        assertThat(c).isNotNull();
        assertThat(c.condition()).isEqualTo("Mostly Cloudy");
        assertThat(c.temperatureC()).isEqualTo(-2.8);
        assertThat(c.feelsLikeC()).isEqualTo(-10.0);
        assertThat(c.feelsLikeType()).isEqualTo("Wind Chill");
        assertThat(c.observedAt()).contains("Ottawa Macdonald-Cartier Int'l Airport");
        assertThat(c.wind()).contains("NW 31 km/h gust 41 km/h");
        assertThat(c.humidity()).contains("56 %");

        // Toronto date at fixed clock: Wednesday 30 December 2026.
        WeatherService.WeatherDay today = w.today();
        assertThat(today).isNotNull();
        assertThat(today.day()).isEqualTo("Wednesday");
        assertThat(today.highC()).isEqualTo(-1);
        assertThat(today.lowC()).isEqualTo(-9);
        assertThat(today.condition()).startsWith("A mix of sun and cloud");

        assertThat(w.dayCount()).isEqualTo(4);
        assertThat(w.nextDays()).extracting(WeatherService.WeatherDay::day)
                .containsExactly("Thursday", "Friday", "Saturday");
        assertThat(w.nextDays().get(0).highC()).isEqualTo(-2);
        assertThat(w.nextDays().get(1).popPercent()).isEqualTo(40);

        // The fixture's only warnings entry is "No watches or warnings in effect".
        assertThat(w.alerts()).isEmpty();
    }

    @Test
    void activeWarningIsProminentInPayload() throws Exception {
        String alertFeed = fixture("ottawa-atom-fixture.xml")
                .replace("<title>No watches or warnings in effect, Ottawa</title>",
                        "<title>Severe Thunderstorm Watch, Ottawa</title>")
                .replace("<summary type=\"html\">No watches or warnings in effect.</summary>",
                        "<summary type=\"html\">Severe thunderstorm watch in effect for Ottawa.</summary>");
        FeedFetcher fetcher = mock(FeedFetcher.class);
        when(fetcher.fetch(eq(WEATHER_URL), isNull(), isNull())).thenReturn(ok(alertFeed, "W/\"etag-2\""));
        WeatherService service = serviceWith(fetcher, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        service.refresh();

        assertThat(service.current().alerts()).hasSize(1);
        assertThat(service.current().alerts().get(0).title()).contains("Severe Thunderstorm Watch");
    }

    @Test
    void fetchFailureKeepsLastGoodAndMarksStale() throws Exception {
        FeedFetcher fetcher = mock(FeedFetcher.class);
        when(fetcher.fetch(eq(WEATHER_URL), isNull(), isNull())).thenReturn(
                ok(fixture("ottawa-atom-fixture.xml"), "W/\"etag-1\""));
        WeatherService service = serviceWith(fetcher, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        service.refresh();

        when(fetcher.fetch(anyString(), anyString(), anyString()))
                .thenThrow(new IllegalStateException("upstream down"));
        service.refresh();

        WeatherService.WeatherResponse w = service.current();
        assertThat(w.current().temperatureC()).isEqualTo(-2.8); // last good retained
        assertThat(w.today().day()).isEqualTo("Wednesday");
        assertThat(w.error()).contains("upstream down");
    }

    @Test
    void failureWithNoLastGoodReturnsAbsentValuesNeverFabricated() throws Exception {
        FeedFetcher fetcher = mock(FeedFetcher.class);
        when(fetcher.fetch(eq(WEATHER_URL), isNull(), isNull()))
                .thenThrow(new IllegalStateException("upstream down"));
        WeatherService service = serviceWith(fetcher, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        service.refresh();

        WeatherService.WeatherResponse w = service.current();
        assertThat(w.stale()).isTrue();
        assertThat(w.current()).isNull();
        assertThat(w.today()).isNull();
        assertThat(w.nextDays()).isEmpty();
        assertThat(w.dayCount()).isZero();
        assertThat(w.alerts()).isEmpty();
    }

    @Test
    void cacheGoesStaleAfterStaleAfterWindow() throws Exception {
        FeedFetcher fetcher = mock(FeedFetcher.class);
        when(fetcher.fetch(eq(WEATHER_URL), isNull(), isNull())).thenReturn(
                ok(fixture("ottawa-atom-fixture.xml"), "W/\"etag-1\""));
        FeedProperties props = new FeedProperties();
        props.getWeather().setStaleAfter(Duration.ofMinutes(5));
        WeatherService service = new WeatherService(props, fetcher, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        service.refresh();
        assertThat(service.current().stale()).isFalse();

        // Age the last contact beyond the stale-after window.
        Field contact = WeatherService.class.getDeclaredField("lastContactedAt");
        contact.setAccessible(true);
        contact.set(service, FIXED_NOW.minusSeconds(600));
        assertThat(service.current().stale()).isTrue();
    }

    @Test
    void notModifiedRefreshKeepsLastGoodPayload() throws Exception {
        FeedFetcher fetcher = mock(FeedFetcher.class);
        when(fetcher.fetch(eq(WEATHER_URL), isNull(), isNull())).thenReturn(
                ok(fixture("ottawa-atom-fixture.xml"), "W/\"etag-1\""));
        WeatherService service = serviceWith(fetcher, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        service.refresh();

        when(fetcher.fetch(eq(WEATHER_URL), anyString(), anyString())).thenReturn(
                new FeedFetchResult(304, null, "https://weather.gc.ca/rss/weather/45.4_-75.7_e.xml"));
        service.refresh();

        WeatherService.WeatherResponse w = service.current();
        assertThat(w.stale()).isFalse();
        assertThat(w.current().temperatureC()).isEqualTo(-2.8);
    }

    @Test
    void worldMetNorwayFixtureParsesIntoCurrentAndDays() throws Exception {
        String nyUrl = "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=40.7128&lon=-74.0060";
        FeedFetcher fetcher = mock(FeedFetcher.class);
        when(fetcher.fetch(eq(nyUrl), isNull(), isNull())).thenReturn(
                new FeedFetchResult(200, fixture("met-no-newyork-fixture.json"), nyUrl));
        WeatherService service = serviceWith(fetcher, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

        WeatherService.WeatherResponse ny = service.current("newyork");
        assertThat(ny.stale()).isFalse();
        assertThat(ny.location()).isEqualTo("New York");
        assertThat(ny.source()).contains("MET Norway");
        assertThat(ny.current()).isNotNull();
        assertThat(ny.current().temperatureC()).isEqualTo(2.0);
        assertThat(ny.current().feelsLikeC()).isEqualTo(-2.0);
        assertThat(ny.current().feelsLikeType()).isEqualTo("Wind Chill");
        assertThat(ny.current().condition()).isEqualTo("Sleet");
        assertThat(ny.current().wind()).isEqualTo("NW 13 km/h");
        assertThat(ny.current().humidity()).isEqualTo("85 %");
        assertThat(ny.today()).isNotNull();
        assertThat(ny.today().highC()).isEqualTo(5);
        assertThat(ny.today().lowC()).isEqualTo(2);
        assertThat(ny.nextDays()).hasSize(3);
    }

    @Test
    void nationalTierReturnsAllowlistedCitiesWithAlertCounts() throws Exception {
        String torontoUrl = "https://weather.gc.ca/rss/weather/43.7_-79.4_e.xml";
        String xml = fixture("ottawa-atom-fixture.xml")
                .replace("<title>No watches or warnings in effect, Ottawa</title>",
                        "<title>Snowfall Warning, Toronto</title>")
                .replace("<summary type=\"html\">No watches or warnings in effect.</summary>",
                        "<summary type=\"html\">15 cm expected.</summary>");
        FeedFetcher fetcher = mock(FeedFetcher.class);
        when(fetcher.fetch(anyString(), any(), any())).thenReturn(
                new FeedFetchResult(503, null, "https://weather.gc.ca/rss/weather/mock"));
        when(fetcher.fetch(eq(torontoUrl), isNull(), isNull())).thenReturn(
                new FeedFetchResult(200, xml, torontoUrl));
        WeatherService service = serviceWith(fetcher, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

        WeatherService.TierWeatherResponse nat = service.tier("national");
        assertThat(nat.tier()).isEqualTo("national");
        assertThat(nat.areas()).hasSize(8);
        WeatherService.AreaSummary toronto = nat.areas().stream()
                .filter(a -> "toronto".equals(a.id())).findFirst().orElseThrow();
        assertThat(toronto.stale()).isFalse();
        assertThat(toronto.alertCount()).isEqualTo(1);
        assertThat(toronto.current().temperatureC()).isEqualTo(-2.8);
    }

    @Test
    void unknownAreaOrTierThrowsIllegalArgument() {
        FeedFetcher fetcher = mock(FeedFetcher.class);
        WeatherService service = serviceWith(fetcher, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        assertThat(service.isValidArea("ottawa")).isTrue();
        assertThat(service.isValidArea("mars")).isFalse();
        assertThatThrownBy(() -> service.current("mars")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.tier("galaxy")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ecccWarmHumidexAndMildOmitWhenAbsent() throws Exception {
        String warmXml = fixture("ottawa-atom-fixture.xml")
                .replace("Current Conditions: Mostly Cloudy, -2.8°C", "Current Conditions: Sunny, 28.5°C")
                .replace("<b>Wind Chill:</b> -10<br/>", "<b>Humidex:</b> 34<br/>");
        String mildXml = fixture("ottawa-atom-fixture.xml")
                .replace("Current Conditions: Mostly Cloudy, -2.8°C", "Current Conditions: Clear, 14.0°C")
                .replace("<b>Wind Chill:</b> -10<br/>", "");

        FeedFetcher fetcher = mock(FeedFetcher.class);
        when(fetcher.fetch(eq(WEATHER_URL), isNull(), isNull()))
                .thenReturn(ok(warmXml, "W/\"warm\""))
                .thenReturn(ok(mildXml, "W/\"mild\""));
        WeatherService service = serviceWith(fetcher, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

        service.refresh();
        WeatherService.WeatherCurrent warm = service.current().current();
        assertThat(warm.temperatureC()).isEqualTo(28.5);
        assertThat(warm.feelsLikeC()).isEqualTo(34.0);
        assertThat(warm.feelsLikeType()).isEqualTo("Humidex");

        // Second refresh with mild conditions omits feels-like honestly
        when(fetcher.fetch(eq(WEATHER_URL), any(), any())).thenReturn(ok(mildXml, "W/\"mild\""));
        service.refresh();
        WeatherService.WeatherCurrent mild = service.current().current();
        assertThat(mild.temperatureC()).isEqualTo(14.0);
        assertThat(mild.feelsLikeC()).isNull();
        assertThat(mild.feelsLikeType()).isNull();
    }

    @Test
    void metNorwayWarmHumidexAndMildOmitWhenAbsent() throws Exception {
        String nyUrl = "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=40.7128&lon=-74.0060";
        String dubaiUrl = "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=25.2048&lon=55.2708";
        String warmJson = fixture("met-no-newyork-fixture.json")
                .replace("\"air_temperature\": 2.0", "\"air_temperature\": 30.0")
                .replace("\"relative_humidity\": 85.4", "\"relative_humidity\": 70.0")
                .replace("\"wind_speed\": 3.5", "\"wind_speed\": 2.0");
        String mildJson = fixture("met-no-newyork-fixture.json")
                .replace("\"air_temperature\": 2.0", "\"air_temperature\": 15.0");

        FeedFetcher fetcher = mock(FeedFetcher.class);
        when(fetcher.fetch(eq(dubaiUrl), isNull(), isNull()))
                .thenReturn(new FeedFetchResult(200, warmJson, dubaiUrl));
        when(fetcher.fetch(eq(nyUrl), isNull(), isNull()))
                .thenReturn(new FeedFetchResult(200, mildJson, nyUrl));
        WeatherService service = serviceWith(fetcher, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

        WeatherService.WeatherCurrent dubai = service.current("dubai").current();
        assertThat(dubai.feelsLikeC()).isEqualTo(41.0);
        assertThat(dubai.feelsLikeType()).isEqualTo("Humidex");

        WeatherService.WeatherCurrent nyMild = service.current("newyork").current();
        assertThat(nyMild.feelsLikeC()).isNull();
        assertThat(nyMild.feelsLikeType()).isNull();
    }
}
