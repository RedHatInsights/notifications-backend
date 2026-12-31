package com.redhat.cloud.notifications.models;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Size;

import java.util.Objects;
import java.util.UUID;

import static com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY;
import static com.fasterxml.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;

/**
 * Workspace entity representing RBAC workspaces for tenant isolation.
 * Each workspace has a UUID fetched from RBAC and an associated org_id.
 * System workspaces (for platform integrations) have org_id = NULL.
 *
 * The workspace ID is NOT auto-generated - it must be explicitly set
 * from RBAC's workspace UUID before persisting.
 */
@Entity
@Table(name = "workspace")
@JsonNaming(SnakeCaseStrategy.class)
public class Workspace extends CreationUpdateTimestamped {

    @Id
    @JsonProperty(access = READ_ONLY)
    private UUID id;  // NOT @GeneratedValue - comes from RBAC or explicit assignment

    @Size(max = 50)
    private String orgId;  // Nullable for system workspace

    @JsonProperty("is_default")
    private boolean isDefault = true;

    public Workspace() {
    }

    /**
     * Validates that the ID is set before persisting.
     * Since we don't use @GeneratedValue, the ID must be explicitly assigned.
     */
    @Override
    protected void additionalPrePersist() {
        if (id == null) {
            throw new IllegalStateException(
                "Workspace ID must be set before persist. "
                + "Workspace IDs come from RBAC and cannot be auto-generated."
            );
        }
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getOrgId() {
        return orgId;
    }

    public void setOrgId(String orgId) {
        this.orgId = orgId;
    }

    public boolean isDefault() {
        return isDefault;
    }

    public void setDefault(boolean isDefault) {
        this.isDefault = isDefault;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        Workspace workspace = (Workspace) o;
        return Objects.equals(id, workspace.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
