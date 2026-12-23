package com.redhat.cloud.notifications.models;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class WorkspaceTest {

    @Test
    void testWorkspaceCreationWithOrgId() {
        Workspace workspace = new Workspace();
        workspace.setId(UUID.randomUUID());
        workspace.setOrgId("test-org-123");

        assertNotNull(workspace.getId());
        assertEquals("test-org-123", workspace.getOrgId());
        assertTrue(workspace.isDefault(), "New workspace should be default by default");
    }

    @Test
    void testSystemWorkspaceCreation() {
        Workspace workspace = new Workspace();
        workspace.setId(UUID.randomUUID());
        workspace.setOrgId(null);

        assertNotNull(workspace.getId());
        assertNull(workspace.getOrgId());
        assertTrue(workspace.isDefault());
    }

    @Test
    void testCustomWorkspaceCreation() {
        Workspace workspace = new Workspace();
        workspace.setId(UUID.randomUUID());
        workspace.setOrgId("test-org-custom");
        workspace.setDefault(false);

        assertNotNull(workspace.getId());
        assertEquals("test-org-custom", workspace.getOrgId());
        assertFalse(workspace.isDefault(), "Custom workspace should not be default");
    }

    @Test
    void testEqualsAndHashCode() {
        UUID id = UUID.randomUUID();

        Workspace workspace1 = new Workspace();
        workspace1.setId(id);
        workspace1.setOrgId("org1");

        Workspace workspace2 = new Workspace();
        workspace2.setId(id);
        workspace2.setOrgId("org2");

        assertEquals(workspace1, workspace2); // Same ID = equal
        assertEquals(workspace1.hashCode(), workspace2.hashCode());
    }
}
