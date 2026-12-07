-- V17: per-item instrument extraction (trading step 4). Derived columns, versioned.
ALTER TABLE items ADD COLUMN extracted_instruments TEXT NOT NULL DEFAULT '';
ALTER TABLE items ADD COLUMN extraction_version INTEGER NOT NULL DEFAULT 0;
CREATE INDEX idx_items_extraction_version ON items (extraction_version, id);
