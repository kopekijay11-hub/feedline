-- V18: per-item event-type classification (trading step 5). Derived columns, versioned.
ALTER TABLE items ADD COLUMN event_type VARCHAR(64) NOT NULL DEFAULT '';
ALTER TABLE items ADD COLUMN event_type_version INTEGER NOT NULL DEFAULT 0;
CREATE INDEX idx_items_event_type_version ON items (event_type_version, id);
