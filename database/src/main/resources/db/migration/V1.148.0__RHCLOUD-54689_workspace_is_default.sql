-- RHCLOUD-54689: Add is_default flag to workspace table.
--
-- Distinguishes the default workspace (created automatically for each org
-- during integration/endpoint creation) from custom workspaces that may be
-- created in the future.
--
-- All existing workspace rows are default workspaces, so the column defaults
-- to TRUE. Future custom-workspace creation paths will set it to FALSE.

ALTER TABLE workspace ADD COLUMN IF NOT EXISTS is_default BOOLEAN NOT NULL DEFAULT TRUE;
