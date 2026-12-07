package ca.feedline.service;

import ca.feedline.repository.FeedFetchWindowRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class FetchWindowCleanupServiceTest {

    @Test
    void deletesRowsOlderThanEightDays() {
        FeedFetchWindowRepository repo = Mockito.mock(FeedFetchWindowRepository.class);
        Instant now = Instant.parse("2026-11-20T00:00:00Z");
        when(repo.deleteFetchedBefore(Instant.parse("2026-11-12T00:00:00Z"))).thenReturn(3);
        FetchWindowCleanupService service =
                new FetchWindowCleanupService(repo, Clock.fixed(now, ZoneOffset.UTC));

        int deleted = service.cleanup();

        assertThat(deleted).isEqualTo(3);
        Mockito.verify(repo).deleteFetchedBefore(Instant.parse("2026-11-12T00:00:00Z"));
    }
}
