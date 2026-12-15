package ca.feedline.web;

import ca.feedline.dto.ClusterDetailDto;
import ca.feedline.service.StoryClusterService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api/v1/clusters")
@ConditionalOnBean(StoryClusterService.class)
public class ClustersController {

    private final StoryClusterService service;

    public ClustersController(StoryClusterService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "List story clusters")
    @ApiResponse(responseCode = "200", description = "list of clusters")
    @ApiResponse(responseCode = "400", description = "invalid sort", content = @Content(mediaType = "application/problem+json"))
    public ResponseEntity<?> list(
            @Parameter(description = "Hours back to include") @RequestParam(name = "sinceHours", required = false) Integer sinceHours,
            @Parameter(description = "Ordering: importance (default), published, or recent")
            @RequestParam(name = "sort", required = false) String sort) {
        String order = (sort == null || sort.isBlank()) ? StoryClusterService.SORT_IMPORTANCE : sort;
        if (!StoryClusterService.SORT_IMPORTANCE.equals(order)
                && !StoryClusterService.SORT_PUBLISHED.equals(order)
                && !StoryClusterService.SORT_RECENT.equals(order)) {
            ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
            problem.setTitle("Invalid sort");
            problem.setDetail("Accepted values: " + StoryClusterService.SORT_IMPORTANCE
                    + ", " + StoryClusterService.SORT_PUBLISHED
                    + ", " + StoryClusterService.SORT_RECENT);
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(problem);
        }
        int h = (sinceHours == null) ? 48 : sinceHours;
        if (h <= 0) {
            h = 48;
        }
        if (h > 168) {
            h = 168;
        }
        return ResponseEntity.ok(service.listClusters(h, order));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get one cluster with members")
    @ApiResponse(responseCode = "200", description = "the cluster")
    @ApiResponse(responseCode = "404", description = "not found", content = @Content(mediaType = "application/problem+json"))
    public ResponseEntity<?> getOne(@PathVariable Long id) {
        ClusterDetailDto dto = service.getCluster(id);
        if (dto == null) {
            ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.NOT_FOUND);
            problem.setTitle("Cluster not found");
            problem.setDetail("No cluster with id " + id);
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(problem);
        }
        return ResponseEntity.ok(dto);
    }
}
