package com.redhat.cloud.notifications.recipients;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public abstract class RecipientSettings {

    public abstract boolean isOnlyAdmins();

    public abstract boolean isIgnoreUserPreferences();

    public abstract Set<UUID> getGroupIds();

    public abstract Set<String> getUsers();

    public abstract Set<String> getEmails();

    /**
     * Internal usernames (Red Hat employees) explicitly targeted by the event. These are
     * resolved separately from the org's users, with no org_id, and filtered to @redhat.com.
     */
    public Set<String> getInternalUsernames() {
        return Collections.emptySet();
    }

    /**
     * Internal email addresses (Red Hat employees) explicitly targeted by the event. These
     * are treated as direct emails and filtered to @redhat.com.
     */
    public Set<String> getInternalEmails() {
        return Collections.emptySet();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }

        if (!(o instanceof RecipientSettings)) {
            return false;
        }

        RecipientSettings that = (RecipientSettings) o;
        return this.isOnlyAdmins() == that.isOnlyAdmins() && this.isIgnoreUserPreferences() == that.isIgnoreUserPreferences() &&
                Objects.equals(this.getGroupIds(), that.getGroupIds()) && Objects.equals(this.getUsers(), that.getUsers()) &&
                Objects.equals(this.getEmails(), that.getEmails()) &&
                Objects.equals(this.getInternalUsernames(), that.getInternalUsernames()) &&
                Objects.equals(this.getInternalEmails(), that.getInternalEmails());
    }

    @Override
    public int hashCode() {
        return Objects.hash(isOnlyAdmins(), isIgnoreUserPreferences(), getGroupIds(), getUsers(), getEmails(),
                getInternalUsernames(), getInternalEmails());
    }

}
