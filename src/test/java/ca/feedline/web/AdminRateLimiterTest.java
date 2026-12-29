package ca.feedline.web;

import ca.feedline.config.FeedProperties;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class AdminRateLimiterTest {

    private static FeedProperties.Admin admin(int maxRequests, int windowSeconds) {
        FeedProperties.Admin admin = new FeedProperties.Admin();
        admin.setRateLimitMaxRequests(maxRequests);
        admin.setRateLimitWindowSeconds(windowSeconds);
        return admin;
    }

    private static final class TickingClock extends Clock {
        private Instant instant;
        TickingClock(Instant instant) { this.instant = instant; }
        void advance(Instant instant) { this.instant = instant; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Instant instant() { return instant; }
        @Override public Clock withZone(ZoneId zone) { return this; }
    }

    private AdminRateLimiter limiter(Instant now, int maxRequests, int windowSeconds) {
        FeedProperties fp = new FeedProperties();
        fp.setAdmin(admin(maxRequests, windowSeconds));
        return new AdminRateLimiter(new TickingClock(now), fp);
    }

    @Test
    void allowsRequestsUpToLimitThenRejects() {
        Instant now = Instant.parse("2026-12-29T00:00:00Z");
        AdminRateLimiter limiter = limiter(now, 3, 60);
        assertThat(limiter.tryAcquire("client-a")).isTrue();
        assertThat(limiter.tryAcquire("client-a")).isTrue();
        assertThat(limiter.tryAcquire("client-a")).isTrue();
        assertThat(limiter.tryAcquire("client-a")).isFalse();
    }

    @Test
    void keysAreIndependent() {
        Instant now = Instant.parse("2026-12-29T00:00:00Z");
        AdminRateLimiter limiter = limiter(now, 1, 60);
        assertThat(limiter.tryAcquire("client-a")).isTrue();
        assertThat(limiter.tryAcquire("client-b")).isTrue();
        assertThat(limiter.tryAcquire("client-a")).isFalse();
    }

    @Test
    void windowResetsAfterExpiry() {
        Instant now = Instant.parse("2026-12-29T00:00:00Z");
        TickingClock clock = new TickingClock(now);
        FeedProperties fp = new FeedProperties();
        fp.setAdmin(admin(1, 60));
        AdminRateLimiter limiter = new AdminRateLimiter(clock, fp);
        assertThat(limiter.tryAcquire("client-a")).isTrue();
        assertThat(limiter.tryAcquire("client-a")).isFalse();
        clock.advance(now.plusSeconds(61));
        assertThat(limiter.tryAcquire("client-a")).isTrue();
    }

    @Test
    void nullKeyTreatedAsAnonymous() {
        Instant now = Instant.parse("2026-12-29T00:00:00Z");
        AdminRateLimiter limiter = limiter(now, 1, 60);
        assertThat(limiter.tryAcquire(null)).isTrue();
        assertThat(limiter.tryAcquire(null)).isFalse();
    }
}
