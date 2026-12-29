package ca.feedline.web;

import ca.feedline.config.FeedProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory fixed-window rate limiter for admin operations, applied in
 * addition to token authentication.
 *
 * <p>Each key (client address by default) gets a fixed window of
 * {@code feed.admin.rate-limit-window-seconds} seconds. Requests beyond
 * {@code feed.admin.rate-limit-max-requests} within the window are rejected.
 */
@Component
public class AdminRateLimiter {

    private static class Window {
        int count;
        Instant start;
    }

    private final Clock clock;
    private final int maxRequests;
    private final int windowSeconds;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    @Autowired
    public AdminRateLimiter(FeedProperties feedProperties) {
        this(Clock.systemUTC(), feedProperties);
    }

    AdminRateLimiter(Clock clock, FeedProperties feedProperties) {
        this.clock = clock;
        FeedProperties.Admin admin = feedProperties == null || feedProperties.getAdmin() == null
                ? new FeedProperties.Admin() : feedProperties.getAdmin();
        this.maxRequests = admin.getRateLimitMaxRequests();
        this.windowSeconds = admin.getRateLimitWindowSeconds();
    }

    /**
     * Records a request for {@code key} and returns {@code true} when it is
     * within the rate limit, {@code false} when the key is over its window.
     */
    public boolean tryAcquire(String key) {
        if (key == null) {
            key = "anonymous";
        }
        Instant now = clock.instant();
        Window w = windows.computeIfAbsent(key, k -> new Window());
        if (w.start == null || now.isAfter(w.start.plusSeconds(windowSeconds))) {
            w.start = now;
            w.count = 0;
        }
        w.count++;
        return w.count <= maxRequests;
    }
}
