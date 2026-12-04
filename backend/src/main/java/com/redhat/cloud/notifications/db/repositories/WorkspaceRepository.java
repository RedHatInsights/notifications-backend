package com.redhat.cloud.notifications.db.repositories;

import com.redhat.cloud.notifications.auth.rbac.workspace.WorkspaceUtils;
import com.redhat.cloud.notifications.models.Workspace;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.InternalServerErrorException;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class WorkspaceRepository {

    /**
     * Well-known UUID for the system workspace (org_id IS NULL).
     *
     * Generated deterministically from "notifications-system-workspace" using
     * UUID v3 (name-based MD5). Same input always produces the same UUID.
     *
     * CRITICAL: This value is also hardcoded in migration V1.143.0. If this constant
     * changes, the migration SQL MUST be updated to match. See test
     * testSystemWorkspaceConstantMatchesMigration() for verification.
     *
     * Expected value: 5d3d4d41-a502-36a6-b724-3b1fcfe41a1a
     */
    private static final UUID SYSTEM_WORKSPACE_ID = UUID.nameUUIDFromBytes(
        "notifications-system-workspace".getBytes(java.nio.charset.StandardCharsets.UTF_8)
    );

    @Inject
    EntityManager entityManager;

    @Inject
    WorkspaceUtils workspaceUtils;

    /**
     * When false, org-scoped endpoints are created without a workspace
     * assignment and no RBAC workspace lookup is performed. This is meant for
     * environments where the workspaces are not available or not supported
     * yet. The workspace bootstrap remains available to assign workspaces
     * explicitly. The system workspace assignment (org_id IS NULL endpoints)
     * is not affected by this flag: it does not depend on RBAC and mirrors
     * what migration V1.143.0 and the bootstrap already do.
     */
    @ConfigProperty(name = "notifications.workspace.auto-assign.enabled", defaultValue = "false")
    boolean workspaceAutoAssignEnabled;

    /**
     * Create or get existing workspace by UUID for a specific org.
     * Used during bootstrap to ensure idempotency.
     *
     * IMPORTANT: This method is for org-specific workspaces only (orgId must NOT be null).
     * For the system workspace (orgId IS NULL), use getSystemWorkspace() instead.
     *
     * Concurrency-safe: Uses INSERT ... ON CONFLICT DO NOTHING to handle
     * concurrent bootstrap requests attempting to create the same workspace.
     * The winning insert succeeds; losers see no-op, then all read back the row.
     */
    @Transactional
    public Workspace createOrGetWorkspace(UUID workspaceId, String orgId) {
        if (orgId == null) {
            throw new IllegalArgumentException(
                "orgId must not be null. Use getSystemWorkspace() for the system workspace."
            );
        }

        // Use native SQL with ON CONFLICT to handle concurrent inserts
        // If workspace already exists (concurrent request won), this is a no-op
        entityManager.createNativeQuery(
            "INSERT INTO workspace (id, org_id, created) " +
            "VALUES (:id, :orgId, NOW()) " +
            "ON CONFLICT (id) DO NOTHING")
            .setParameter("id", workspaceId)
            .setParameter("orgId", orgId)
            .executeUpdate();

        // Always read back to get the workspace (whether just inserted or pre-existing)
        Workspace workspace = entityManager.find(Workspace.class, workspaceId);
        if (workspace == null) {
            throw new IllegalStateException(
                "Workspace not found after insert: id=" + workspaceId + ", orgId=" + orgId
            );
        }

        // Validate that the workspace belongs to the expected org
        // This catches the scenario where RBAC returns the same workspace UUID for different orgs
        if (!orgId.equals(workspace.getOrgId())) {
            throw new IllegalStateException(
                "Workspace UUID collision detected: workspace " + workspaceId +
                " already exists for org_id=" + workspace.getOrgId() +
                " but was requested for org_id=" + orgId +
                ". This indicates either a bug in RBAC workspace assignment or data corruption."
            );
        }

        Log.debugf("Workspace ready: id=%s, orgId=%s", workspaceId, orgId);
        return workspace;
    }

    /**
     * Get the system workspace (org_id IS NULL).
     * The system workspace is created by the database migration V1.143.0.
     *
     * @return the system workspace
     * @throws IllegalStateException if system workspace does not exist
     */
    public Workspace getSystemWorkspace() {
        Workspace workspace = entityManager.find(Workspace.class, SYSTEM_WORKSPACE_ID);
        if (workspace == null) {
            throw new IllegalStateException(
                "System workspace not found. Migration V1.143.0 should have created it: id=" + SYSTEM_WORKSPACE_ID
            );
        }

        Log.debugf("System workspace: id=%s", workspace.getId());
        return workspace;
    }

    /**
     * Get the system workspace (org_id IS NULL), creating it if it does not
     * exist. Unlike {@link #getSystemWorkspace()}, this method is self-healing
     * and never throws when the workspace is missing: it recreates it the same
     * way the workspace bootstrap does.
     *
     * Used when system endpoints (org_id IS NULL) are created, so that they
     * are assigned to the system workspace right away. See RHCLOUD-52400.
     *
     * @return the system workspace
     */
    @Transactional
    public Workspace getOrCreateSystemWorkspace() {
        Workspace workspace = entityManager.find(Workspace.class, SYSTEM_WORKSPACE_ID);
        if (workspace == null) {
            // Mirrors the INSERT from migration V1.143.0. The ON CONFLICT DO
            // NOTHING clause makes this safe under concurrency.
            createSystemWorkspace();
            workspace = entityManager.find(Workspace.class, SYSTEM_WORKSPACE_ID);
        }
        if (workspace == null) {
            throw new IllegalStateException(
                "System workspace not found after creation attempt: id=" + SYSTEM_WORKSPACE_ID
            );
        }
        return workspace;
    }

    /**
     * Resolves the organization's default workspace, creating its record if it
     * does not exist yet. See RHCLOUD-52400.
     *
     * When the workspace auto-assignment is disabled
     * (notifications.workspace.auto-assign.enabled=false), no RBAC lookup is
     * performed and null is returned: the callers then create the endpoints
     * without a workspace assignment, exactly as they did before the
     * workspace feature was introduced.
     *
     * If the workspace lookup from RBAC fails, an internal server error is
     * thrown. If RBAC does not return any workspace ID — which may happen for
     * legacy organizations — null is returned after logging a warning; the
     * caller should then proceed without a workspace assignment and a future
     * bootstrap run can assign it.
     *
     * @param orgId the organization to resolve the default workspace from.
     * @return the organization's default workspace, or null when the
     *         auto-assignment is disabled or RBAC does not return any
     *         workspace ID for the org.
     */
    public Workspace getOrCreateOrgWorkspace(String orgId) {
        if (!workspaceAutoAssignEnabled) {
            Log.debugf("[org_id: %s] Workspace auto-assignment is disabled (notifications.workspace.auto-assign.enabled=false)", orgId);
            return null;
        }

        final UUID workspaceId;
        try {
            workspaceId = workspaceUtils.getDefaultWorkspaceId(orgId);
        } catch (final Exception e) {
            throw new InternalServerErrorException("Failed to create the integration: the default workspace lookup from RBAC failed", e);
        }

        if (workspaceId == null) {
            Log.warnf("[org_id: %s] No default workspace ID was returned by RBAC; proceeding without a workspace assignment", orgId);
            return null;
        }

        try {
            return createOrGetWorkspace(workspaceId, orgId);
        } catch (final Exception e) {
            throw new InternalServerErrorException("Failed to create the integration: the workspace record could not be created", e);
        }
    }

    /**
     * Get distinct org IDs that have at least one endpoint without a workspace assignment.
     * Used by bootstrap to identify which orgs need workspace processing.
     *
     * @return list of org IDs that have endpoints where workspace_id IS NULL
     */
    public List<String> getOrgIdsNeedingWorkspaceAssignment() {
        String hql = "SELECT DISTINCT e.orgId FROM Endpoint e " +
                     "WHERE e.orgId IS NOT NULL AND e.workspace IS NULL " +
                     "ORDER BY e.orgId";
        return entityManager.createQuery(hql, String.class).getResultList();
    }

    /**
     * Check if any system endpoints (orgId IS NULL) need workspace assignment.
     * Used by bootstrap to determine whether system endpoint processing is needed.
     *
     * @return true if at least one system endpoint has workspace_id IS NULL
     */
    public boolean hasSystemEndpointsNeedingAssignment() {
        Long count = entityManager.createQuery(
            "SELECT COUNT(e) FROM Endpoint e WHERE e.orgId IS NULL AND e.workspace IS NULL",
            Long.class
        ).getSingleResult();
        return count > 0;
    }

    /**
     * Bulk update endpoints to assign workspace.
     * Updates ALL endpoints for the org to guarantee consistency.
     * More efficient than loading/updating entities one by one.
     */
    @Transactional
    public int assignWorkspaceToEndpoints(UUID workspaceId, String orgId) {
        // Get the workspace entity to set the relationship
        Workspace workspace = entityManager.getReference(Workspace.class, workspaceId);

        String hql = "UPDATE Endpoint e SET e.workspace = :workspace " +
                     "WHERE e.orgId = :orgId";
        return entityManager.createQuery(hql)
            .setParameter("workspace", workspace)
            .setParameter("orgId", orgId)
            .executeUpdate();
    }

    /**
     * Assign system workspace to system integrations (orgId IS NULL).
     * Updates ALL system endpoints to guarantee consistency.
     *
     * Note: Migration V1.143.0 assigns existing system endpoints. This method
     * handles system endpoints created after the migration runs.
     */
    @Transactional
    public int assignSystemWorkspace(UUID systemWorkspaceId) {
        // Get the workspace entity to set the relationship
        Workspace workspace = entityManager.getReference(Workspace.class, systemWorkspaceId);

        String hql = "UPDATE Endpoint e SET e.workspace = :workspace " +
                     "WHERE e.orgId IS NULL";
        return entityManager.createQuery(hql)
            .setParameter("workspace", workspace)
            .executeUpdate();
    }

    /**
     * Count all workspace records.
     * Used by reset endpoint to report how many workspaces will be deleted.
     */
    public long countAllWorkspaces() {
        return ((Number) entityManager.createNativeQuery("SELECT COUNT(*) FROM workspace")
            .getSingleResult()).longValue();
    }

    /**
     * Count endpoints that have a workspace assigned.
     * Used by reset endpoint to report how many endpoints will be reset.
     */
    public long countEndpointsWithWorkspace() {
        return ((Number) entityManager.createNativeQuery(
            "SELECT COUNT(*) FROM endpoints WHERE workspace_id IS NOT NULL")
            .getSingleResult()).longValue();
    }

    /**
     * Delete all workspace records.
     * FK constraint ON DELETE SET NULL automatically sets endpoint.workspace_id = NULL.
     * Used by reset endpoint to clear all workspace assignments.
     */
    @Transactional
    public void deleteAllWorkspaces() {
        int deleted = entityManager.createNativeQuery("DELETE FROM workspace")
            .executeUpdate();

        // Flush to ensure DELETE is sent to database immediately
        entityManager.flush();

        Log.infof("Deleted %d workspace records", deleted);
    }

    /**
     * Create the system workspace record.
     * Mirrors the INSERT from migration V1.143.0.
     * Used by reset endpoint to restore the system workspace after deletion.
     */
    @Transactional
    public void createSystemWorkspace() {
        // Use native SQL to insert with explicit UUID (same as migration)
        entityManager.createNativeQuery(
            "INSERT INTO workspace (id, org_id, created) " +
            "VALUES (:id, NULL, NOW()) " +
            "ON CONFLICT (id) DO NOTHING")
            .setParameter("id", SYSTEM_WORKSPACE_ID)
            .executeUpdate();

        Log.infof("Created system workspace: id=%s", SYSTEM_WORKSPACE_ID);
    }
}
