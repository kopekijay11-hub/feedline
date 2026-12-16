package ca.feedline.health;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/sources/lag")
public class SourcesLagController {

    private final SourceLagService service;

    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "injected Spring service")
    public SourcesLagController(SourceLagService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<List<SourceLag>> lag(
            @RequestParam(name = "days", required = false, defaultValue = "7") Integer days) {
        if (days < SourceLagService.MIN_DAYS || days > SourceLagService.MAX_DAYS) {
            throw new IllegalArgumentException("days must be between 1 and 30");
        }
        return ResponseEntity.ok(service.lags(days));
    }
}
