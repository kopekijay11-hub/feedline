-- V19: per-cluster importance score (trading step 6). Derived columns, versioned.
ALTER TABLE story_clusters ADD COLUMN importance_score INTEGER NOT NULL DEFAULT 0;
ALTER TABLE story_clusters ADD COLUMN importance_version INTEGER NOT NULL DEFAULT 0;
