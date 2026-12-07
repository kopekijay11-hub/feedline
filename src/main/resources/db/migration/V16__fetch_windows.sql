-- V16: per-fetch feed window sizes (telemetry for the SPARSE_WINDOW scorecard rule).
-- Operational telemetry, NOT history: rows are purged after 8 days and cascade
-- with their source. Unlike cluster_bank_versions, these rows must NOT outlive
-- the source they describe.
CREATE TABLE feed_fetch_windows (
    id BIGSERIAL PRIMARY KEY,
    source_id BIGINT NOT NULL REFERENCES feed_sources(id) ON DELETE CASCADE,
    fetched_at TIMESTAMP NOT NULL,
    window_size INTEGER NOT NULL
);
CREATE INDEX idx_fetch_windows_source_time
    ON feed_fetch_windows (source_id, fetched_at);
