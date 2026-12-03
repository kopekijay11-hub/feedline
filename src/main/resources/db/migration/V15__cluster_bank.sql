-- V15: FRONTLINE cluster banking — append-only snapshots
-- of story clusters. Deliberately NO foreign key to
-- story_clusters: a cascade would destroy banked history
-- when a cluster is merged away; a restrict would break
-- clustering. Bank rows outlive the clusters they record.
CREATE TABLE cluster_bank_versions (
    id BIGSERIAL PRIMARY KEY,
    cluster_id BIGINT NOT NULL,
    banked_at TIMESTAMP NOT NULL,
    representative_item_id BIGINT,
    representative_title TEXT,
    cluster_created_at TIMESTAMP,
    first_seen_at TIMESTAMP NOT NULL,
    last_seen_at TIMESTAMP NOT NULL,
    member_count INTEGER NOT NULL,
    state_hash VARCHAR(64) NOT NULL,
    vanished BOOLEAN NOT NULL DEFAULT FALSE,
    payload TEXT NOT NULL
);
CREATE INDEX idx_cluster_bank_cluster
    ON cluster_bank_versions (cluster_id, banked_at);
CREATE INDEX idx_cluster_bank_first_seen
    ON cluster_bank_versions (first_seen_at);
