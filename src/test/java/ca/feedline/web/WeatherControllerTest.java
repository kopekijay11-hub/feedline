package ca.feedline.web;

import ca.feedline.config.FeedProperties;
import ca.feedline.service.WeatherService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Hermetic slice test for the Ottawa weather endpoint: WeatherService mocked,
 * no live network, no database.
 */
@WebMvcTest(WeatherController.class)
class WeatherControllerTest {

    @TestConfiguration
    static class Config {
        @Bean
        FeedProperties feedProperties() {
            return new FeedProperties();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private WeatherService weather;

    @Test
    void weatherEndpointReturnsCachedPayloadWithTorontoTimestamp() throws Exception {
        when(weather.current()).thenReturn(new WeatherService.WeatherResponse(
                "Environment and Climate Change Canada — Ottawa (weather.gc.ca public feed)",
                "Ottawa", false, "Wed Dec 30, 2026, 1:00 AM EST",
                "2026-12-30T06:00:00Z", null,
                new WeatherService.WeatherCurrent("Mostly Cloudy", -2.8, -10.0, "Wind Chill",
                        "Ottawa Macdonald-Cartier Int'l Airport 1:00 AM EST Wednesday 30 December 2026",
                        "NW 31 km/h gust 41 km/h", "56 %"),
                new WeatherService.WeatherDay("Wednesday", -1, -9,
                        "A mix of sun and cloud", 30),
                java.util.List.of(new WeatherService.WeatherDay("Thursday", -2, -9, "Sunny", null)),
                2, java.util.List.of()));

        mockMvc.perform(get("/api/v1/weather"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("Environment and Climate Change Canada — Ottawa (weather.gc.ca public feed)"))
                .andExpect(jsonPath("$.location").value("Ottawa"))
                .andExpect(jsonPath("$.stale").value(false))
                .andExpect(jsonPath("$.updatedAt").value("Wed Dec 30, 2026, 1:00 AM EST"))
                .andExpect(jsonPath("$.current.condition").value("Mostly Cloudy"))
                .andExpect(jsonPath("$.current.temperatureC").value(-2.8))
                .andExpect(jsonPath("$.current.feelsLikeC").value(-10.0))
                .andExpect(jsonPath("$.current.feelsLikeType").value("Wind Chill"))
                .andExpect(jsonPath("$.today.day").value("Wednesday"))
                .andExpect(jsonPath("$.today.highC").value(-1))
                .andExpect(jsonPath("$.dayCount").value(2));
    }

    @Test
    void weatherEndpointReportsStaleAndAbsentDataHonestly() throws Exception {
        when(weather.current()).thenReturn(new WeatherService.WeatherResponse(
                "Environment and Climate Change Canada — Ottawa (weather.gc.ca public feed)",
                "Ottawa", true, null, null, "upstream down",
                null, null, java.util.List.of(), 0, java.util.List.of()));

        mockMvc.perform(get("/api/v1/weather"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stale").value(true))
                .andExpect(jsonPath("$.error").value("upstream down"))
                .andExpect(jsonPath("$.current").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.dayCount").value(0));
    }

    @Test
    void unknownAreaReturns400() throws Exception {
        when(weather.isValidArea("mars")).thenReturn(false);
        mockMvc.perform(get("/api/v1/weather").param("area", "mars"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void tierEndpointReturns200ForValidTierAnd400ForUnknown() throws Exception {
        when(weather.isValidTier("national")).thenReturn(true);
        when(weather.tier("national")).thenReturn(new WeatherService.TierWeatherResponse(
                "national", "Environment and Climate Change Canada",
                java.util.List.of()));

        mockMvc.perform(get("/api/v1/weather/tier").param("tier", "national"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tier").value("national"));

        when(weather.isValidTier("galaxy")).thenReturn(false);
        mockMvc.perform(get("/api/v1/weather/tier").param("tier", "galaxy"))
                .andExpect(status().isBadRequest());
    }
}
