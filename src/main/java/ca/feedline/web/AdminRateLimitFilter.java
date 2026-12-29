package ca.feedline.web;

import ca.feedline.config.FeedProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Rate limits admin operations beyond token authentication, keyed by client
 * address. Requests over the window receive {@code 429 Too Many Requests}.
 *
 * <p>In {@code @WebMvcTest} slices where no {@link AdminRateLimiter} bean is
 * registered, rate limiting is silently skipped so the slice still boots.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring injection")
public class AdminRateLimitFilter extends OncePerRequestFilter {

    private final ObjectProvider<AdminRateLimiter> rateLimiter;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AdminRateLimitFilter(ObjectProvider<AdminRateLimiter> rateLimiter) {
        this.rateLimiter = rateLimiter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path == null || !path.startsWith("/api/v1/admin/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        AdminRateLimiter limiter = rateLimiter.getIfAvailable();
        if (limiter != null) {
            String key = request.getRemoteAddr();
            if (key == null || key.isBlank()) {
                key = "anonymous";
            }
            if (!limiter.tryAcquire(key)) {
                response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                response.setHeader("Retry-After", String.valueOf(60));
                ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.TOO_MANY_REQUESTS);
                problem.setTitle("Too many requests");
                problem.setDetail("Admin rate limit exceeded; try again later");
                objectMapper.writeValue(response.getWriter(), problem);
                return;
            }
        }
        filterChain.doFilter(request, response);
    }
}
