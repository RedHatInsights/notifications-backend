package com.redhat.cloud.notifications.recipients.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonIgnoreProperties(ignoreUnknown = true)
public class RecipientSettings {

    private boolean adminsOnly;
    private boolean ignoreUserPreferences;
    /**
     * Legacy single-group field. Kept for backward compatibility with producers that still send
     * {@code group_uuid}; new producers send {@link #groupIds}. Consumers must read the effective
     * set via {@link #getEffectiveGroupIds()} rather than either field directly.
     */
    private UUID groupUUID;
    private Set<UUID> groupIds;
    private Set<String> users;
    private Set<String> internalUsernames;

    /**
     * Default constructor for the automatic deserialization of objects.
     */
    public RecipientSettings() { }

    /**
     * Constructor used in the tests, mainly.
     * @param adminsOnly is the email just for administrators?
     * @param ignoreUserPreferences should we ignore user preferences?
     * @param groupUUID should we notify the entire group?
     * @param usernames the set of usernames we need to notify.
     */
    public RecipientSettings(final boolean adminsOnly, final boolean ignoreUserPreferences, final UUID groupUUID, final Set<String> usernames) {
        this(adminsOnly, ignoreUserPreferences, groupUUID, usernames, null);
    }

    /**
     * Constructor used in the tests, mainly.
     * @param adminsOnly is the email just for administrators?
     * @param ignoreUserPreferences should we ignore user preferences?
     * @param groupUUID should we notify the entire group?
     * @param usernames the set of usernames we need to notify.
     * @param internalUsernames the set of internal (Red Hat employee) usernames to notify.
     */
    public RecipientSettings(final boolean adminsOnly, final boolean ignoreUserPreferences, final UUID groupUUID, final Set<String> usernames, final Set<String> internalUsernames) {
        this.adminsOnly = adminsOnly;
        this.ignoreUserPreferences = ignoreUserPreferences;
        this.groupUUID = groupUUID;
        this.users = usernames;
        this.internalUsernames = internalUsernames;
    }

    public boolean isAdminsOnly() {
        return this.adminsOnly;
    }

    public boolean isIgnoreUserPreferences() {
        return this.ignoreUserPreferences;
    }

    public UUID getGroupUUID() {
        return this.groupUUID;
    }

    public Set<UUID> getGroupIds() {
        return this.groupIds;
    }

    public void setGroupIds(final Set<UUID> groupIds) {
        this.groupIds = groupIds;
    }

    /**
     * Returns the group IDs this recipient block targets, reading the new {@code group_ids} field
     * when present and falling back to the legacy single {@code group_uuid} otherwise. Never returns
     * {@code null}; an empty set means "no group targeting" (resolve against all org users).
     */
    @JsonIgnore
    public Set<UUID> getEffectiveGroupIds() {
        if (this.groupIds != null && !this.groupIds.isEmpty()) {
            return this.groupIds;
        }
        if (this.groupUUID != null) {
            return Set.of(this.groupUUID);
        }
        return Collections.emptySet();
    }

    public Set<String> getUsers() {
        return this.users;
    }

    public Set<String> getInternalUsernames() {
        return this.internalUsernames;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        RecipientSettings that = (RecipientSettings) o;
        return adminsOnly == that.adminsOnly && ignoreUserPreferences == that.ignoreUserPreferences && Objects.equals(groupUUID, that.groupUUID)
                && Objects.equals(groupIds, that.groupIds) && Objects.equals(users, that.users) && Objects.equals(internalUsernames, that.internalUsernames);
    }

    @Override
    public int hashCode() {
        return Objects.hash(adminsOnly, ignoreUserPreferences, groupUUID, groupIds, users, internalUsernames);
    }
}
