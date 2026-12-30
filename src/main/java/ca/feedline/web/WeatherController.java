package ca.feedline.web;

import ca.feedline.service.WeatherService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ottawa weather panel data. Served from the server-side cache maintained by
 * {@link WeatherService} (Environment and Climate Change Canada public feed,
 * refreshed on the {@code feed.weather.refresh} cadence). Never scraped, never
 * fabricated: when the upstream feed is unavailable the last good payload is
 * served with {@code stale} set.
 */
@RestController
@RequestMapping("/api/v1/weather")
public class WeatherController {

    private final WeatherService weather;

    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring injection")
    public WeatherController(WeatherService weather) {
        this.weather = weather;
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Ottawa weather (server-side cache)",
            description = "Current conditions and forecast for Ottawa from Environment and Climate Change Canada. "
                    + "Refreshed server-side; carries a stale flag when the cache is older than feed.weather.stale-after.")
    @ApiResponse(responseCode = "200", description = "Ottawa weather payload",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = WeatherService.WeatherResponse.class)))
    public ResponseEntity<WeatherService.WeatherResponse> weather() {
        return ResponseEntity.ok(weather.current());
    }
}
