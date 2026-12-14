-- The tasks application under the rhel bundle was decommissioned (RHCLOUD-51310).
-- This migration removes the application and cascades to its event types
-- (executed-task-completed, job-failed) and related records.
DELETE FROM applications a
    WHERE a.name = 'tasks'
    AND EXISTS (SELECT 1 FROM bundles b WHERE b.name = 'rhel' AND b.id = a.bundle_id);
