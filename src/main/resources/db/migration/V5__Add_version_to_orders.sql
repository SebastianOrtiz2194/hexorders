-- Optimistic locking: each update checks the version it read and increments it,
-- so an update based on stale data is rejected. Existing orders start at 0.
-- The default stays so that inserts that do not set the column keep working.
ALTER TABLE orders ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
