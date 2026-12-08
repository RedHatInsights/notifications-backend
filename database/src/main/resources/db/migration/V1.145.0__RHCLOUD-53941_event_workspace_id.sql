-- RHCLOUD-53941: add a nullable workspace_id FK on the event table.
--
-- Events are stamped with a workspace at ingestion: producers may set a top-level
-- workspace_id on the action; events without one get the org's default workspace
-- (resolved via RBAC) before persistence. No backfill is needed: events are retained
-- for ~15 days and cleaned up by the existing job, so unstamped rows simply age out.
-- The column stays nullable during the transition window.

ALTER TABLE event ADD COLUMN IF NOT EXISTS workspace_id UUID;

-- SET NULL (not CASCADE): removing a workspace must not delete the events referencing it.
ALTER TABLE event ADD CONSTRAINT fk_event_workspace_id
    FOREIGN KEY (workspace_id)
    REFERENCES workspace(id)
    ON DELETE SET NULL;

-- Partial index: existing rows (and churn from the ~15-day retention) have a NULL
-- workspace_id, so excluding NULLs means there is effectively nothing to index on a
-- table with millions of rows. The index starts empty and only grows as events get
-- stamped, keeping index creation (and its lock) near-instant instead of scanning
-- and indexing every existing row.
CREATE INDEX IF NOT EXISTS ix_event_workspace_id ON event (workspace_id)
    WHERE workspace_id IS NOT NULL;
