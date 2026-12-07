package ca.feedline.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "feed_fetch_windows",
        indexes = @Index(name = "idx_fetch_windows_source_time", columnList = "source_id, fetched_at"))
public class FeedFetchWindow {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "source_id", nullable = false)
    private Long sourceId;

    @Column(name = "fetched_at", nullable = false)
    private Instant fetchedAt;

    @Column(name = "window_size", nullable = false)
    private Integer windowSize;

    protected FeedFetchWindow() {
    }

    public FeedFetchWindow(Long sourceId, Instant fetchedAt, Integer windowSize) {
        this.sourceId = sourceId;
        this.fetchedAt = fetchedAt;
        this.windowSize = windowSize;
    }

    public Long getId() { return id; }
    public Long getSourceId() { return sourceId; }
    public Instant getFetchedAt() { return fetchedAt; }
    public Integer getWindowSize() { return windowSize; }
}
