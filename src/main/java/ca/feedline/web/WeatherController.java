package ca.feedline.web;

import ca.feedline.service.WeatherService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Local, National, and World weather plus ECCC radar endpoints. Served from
 * the server-side cache maintained by {@link WeatherService}. Area and tier
 * parameters are strictly allowlisted (unknown values return HTTP 400).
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
            summary = "Weather for an allowlisted area (default ottawa)",
            description = "Current conditions and forecast for an allowlisted Local, National, or World area. "
                    + "Unknown area IDs return HTTP 400.")
    @ApiResponse(responseCode = "200", description = "Weather payload",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = WeatherService.WeatherResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown area")
    public ResponseEntity<WeatherService.WeatherResponse> weather(
            @RequestParam(value = "area", required = false) String area) {
        if (area == null) {
            return ResponseEntity.ok(weather.current());
        }
        if (!weather.isValidArea(area)) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(weather.current(area));
    }

    @GetMapping(value = "/tier", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "All allowlisted cities/areas for a tier (local, national, world)",
            description = "Returns cached weather summaries and forecasts for all allowlisted areas in the tier.")
    @ApiResponse(responseCode = "200", description = "Tier weather payload")
    @ApiResponse(responseCode = "400", description = "Unknown tier")
    public ResponseEntity<WeatherService.TierWeatherResponse> tier(
            @RequestParam("tier") String tier) {
        if (!weather.isValidTier(tier)) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(weather.tier(tier));
    }

    @GetMapping(value = "/radar", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Latest ECCC radar metadata for a Canadian area",
            description = "Returns latest radar frame timestamp (America/Toronto HH:MM) and image URL, "
                    + "or available=false when unavailable. Unknown or non-Canadian areas return HTTP 400.")
    @ApiResponse(responseCode = "200", description = "Radar metadata")
    @ApiResponse(responseCode = "400", description = "Unknown or unsupported area")
    public ResponseEntity<WeatherService.RadarResponse> radar(
            @RequestParam(value = "area", defaultValue = "ottawa") String area) {
        if (!weather.isValidArea(area) || !weather.hasRadar(area)) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(weather.radar(area));
    }

    @GetMapping(value = "/radar/image", produces = MediaType.IMAGE_GIF_VALUE)
    @Operation(
            summary = "Latest ECCC radar GIF image for a Canadian area",
            description = "Serves the cached ECCC CAPPI radar GIF for an allowlisted Canadian area.")
    @ApiResponse(responseCode = "200", description = "Radar GIF bytes")
    @ApiResponse(responseCode = "400", description = "Unknown or unsupported area")
    @ApiResponse(responseCode = "503", description = "Radar frame temporarily unavailable")
    public ResponseEntity<byte[]> radarImage(
            @RequestParam(value = "area", defaultValue = "ottawa") String area) {
        if (!weather.isValidArea(area) || !weather.hasRadar(area)) {
            return ResponseEntity.badRequest().build();
        }
        WeatherService.RadarImage image = weather.radarImage(area);
        if (image == null || image.bytes() == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        MediaType type = MediaType.IMAGE_GIF;
        if (image.contentType() != null && !image.contentType().isBlank()) {
            try {
                type = MediaType.parseMediaType(image.contentType());
            } catch (IllegalArgumentException ignored) {
                type = MediaType.IMAGE_GIF;
            }
        }
        return ResponseEntity.ok()
                .contentType(type)
                .cacheControl(CacheControl.noCache())
                .body(image.bytes());
    }
}
