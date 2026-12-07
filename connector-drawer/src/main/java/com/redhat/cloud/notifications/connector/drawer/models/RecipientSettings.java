package com.redhat.cloud.notifications.connector.drawer.models;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@RegisterForReflection
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class RecipientSettings {

    private boolean adminsOnly;
    private boolean ignoreUserPreferences;
    private UUID groupUUID;
    private Set<String> users;
    private Set<String> internalUsernames;

    /**
     * Default constructor for the automatic deserialization of objects.
     */
    public RecipientSettings() { }

    /**
     * Constructor used in the tests, mainly.
     * @param adminsOnly is the drawer notification just for administrators?
     * @param ignoreUserPreferences should we ignore user preferences?
     * @param groupUUID should we notify the entire group?
     * @param usernames the set of usernames we need to notify.
     */
    public RecipientSettings(final boolean adminsOnly, final boolean ignoreUserPreferences, final UUID groupUUID, final Set<String> usernames) {
        this(adminsOnly, ignoreUserPreferences, groupUUID, usernames, null);
    }

    /**
     * Constructor used in the tests, mainly.
     * @param adminsOnly is the drawer notification just for administrators?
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

    public Set<String> getUsers() {
        return this.users;
    }

    public Set<String> getInternalUsernames() {
        return this.internalUsernames;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }

        if (o == null || this.getClass() != o.getClass()) {
            return false;
        }

        final RecipientSettings that = (RecipientSettings) o;
        return Objects.equals(this.adminsOnly, that.adminsOnly) &&
            Objects.equals(this.ignoreUserPreferences, that.ignoreUserPreferences) &&
            Objects.equals(this.groupUUID, that.groupUUID) &&
            Objects.equals(this.users, that.users) &&
            Objects.equals(this.internalUsernames, that.internalUsernames);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            this.adminsOnly ? 1 : 0,
            this.ignoreUserPreferences ? 1 : 0,
            (this.groupUUID != null ? groupUUID.hashCode() : 0),
            (this.users != null ? users.hashCode() : 0),
            (this.internalUsernames != null ? internalUsernames.hashCode() : 0)
        );
    }
}
