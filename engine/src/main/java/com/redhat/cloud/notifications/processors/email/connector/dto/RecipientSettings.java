package com.redhat.cloud.notifications.processors.email.connector.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Represents the data structure for the recipient settings which will be used
 * in the connector to fetch data from RBAC and filter it out.
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class RecipientSettings {

    private boolean adminsOnly;
    private boolean ignoreUserPreferences;
    /**
     * Legacy single-group field. Kept for backward compatibility with consumers that still read
     * {@code group_uuid}; new code should use {@link #groupIds}. Populated alongside it during the
     * transition window.
     */
    private UUID groupUUID;
    private Set<UUID> groupIds;
    private Set<String> users;
    private Set<String> emails;
    private Set<String> internalUsernames;
    private Set<String> internalEmails;

    public RecipientSettings() {
    }

    public RecipientSettings(final boolean adminsOnly, final boolean ignoreUserPreferences, final UUID groupUUID, final Set<String> users, final Set<String> emails) {
        this(adminsOnly, ignoreUserPreferences, groupUUID, users, emails, null, null);
    }

    public RecipientSettings(final boolean adminsOnly, final boolean ignoreUserPreferences, final UUID groupUUID, final Set<String> users, final Set<String> emails,
                             final Set<String> internalUsernames, final Set<String> internalEmails) {
        this.adminsOnly = adminsOnly;
        this.ignoreUserPreferences = ignoreUserPreferences;
        this.groupUUID = groupUUID;
        this.users = users;
        this.emails = emails;
        this.internalUsernames = internalUsernames;
        this.internalEmails = internalEmails;
    }

    public RecipientSettings(final com.redhat.cloud.notifications.recipients.RecipientSettings recipientSettings) {
        this.adminsOnly = recipientSettings.isOnlyAdmins();
        this.ignoreUserPreferences = recipientSettings.isIgnoreUserPreferences();
        this.groupIds = recipientSettings.getGroupIds();
        // Populate the legacy single-group field too, so consumers that have not yet migrated to
        // group_ids keep resolving a group during the transition window. A deterministic element is
        // chosen (not iterator order) because groupUUID participates in equals()/hashCode() and the
        // downstream @CacheResult key, so logically-equal settings must derive the same value.
        this.groupUUID = (this.groupIds == null || this.groupIds.isEmpty()) ? null : Collections.min(this.groupIds);
        this.users = recipientSettings.getUsers();
        this.emails = recipientSettings.getEmails();
        this.internalUsernames = recipientSettings.getInternalUsernames();
        this.internalEmails = recipientSettings.getInternalEmails();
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

    public Set<String> getUsers() {
        return this.users;
    }

    public Set<String> getEmails() {
        return emails;
    }

    public Set<String> getInternalUsernames() {
        return internalUsernames;
    }

    public Set<String> getInternalEmails() {
        return internalEmails;
    }

    public void setAdminsOnly(boolean adminsOnly) {
        this.adminsOnly = adminsOnly;
    }

    public void setIgnoreUserPreferences(boolean ignoreUserPreferences) {
        this.ignoreUserPreferences = ignoreUserPreferences;
    }

    public void setGroupUUID(UUID groupUUID) {
        this.groupUUID = groupUUID;
    }

    public void setGroupIds(Set<UUID> groupIds) {
        this.groupIds = groupIds;
    }

    public void setUsers(Set<String> users) {
        this.users = users;
    }

    public void setEmails(Set<String> emails) {
        this.emails = emails;
    }

    public void setInternalUsernames(Set<String> internalUsernames) {
        this.internalUsernames = internalUsernames;
    }

    public void setInternalEmails(Set<String> internalEmails) {
        this.internalEmails = internalEmails;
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

        return this.adminsOnly == that.adminsOnly
            && this.ignoreUserPreferences == that.ignoreUserPreferences
            && Objects.equals(this.groupUUID, that.groupUUID)
            && Objects.equals(this.groupIds, that.groupIds)
            && Objects.equals(this.users, that.users)
            && Objects.equals(this.emails, that.emails)
            && Objects.equals(this.internalUsernames, that.internalUsernames)
            && Objects.equals(this.internalEmails, that.internalEmails);
    }

    @Override
    public int hashCode() {
        return Objects.hash(adminsOnly, ignoreUserPreferences, groupUUID, groupIds, users, emails, internalUsernames, internalEmails);
    }
}
