package com.redhat.cloud.notifications.recipients.request;

import com.redhat.cloud.notifications.models.Endpoint;
import com.redhat.cloud.notifications.models.SystemSubscriptionProperties;
import com.redhat.cloud.notifications.recipients.RecipientSettings;

import java.util.Collections;
import java.util.Set;
import java.util.UUID;

public class EndpointRecipientSettings extends RecipientSettings {

    private final Endpoint endpoint;

    public EndpointRecipientSettings(Endpoint endpoint) {
        this.endpoint = endpoint;
    }

    @Override
    public boolean isOnlyAdmins() {
        return endpoint.getProperties(SystemSubscriptionProperties.class).isOnlyAdmins();
    }

    @Override
    public boolean isIgnoreUserPreferences() {
        return false;
    }

    @Override
    public Set<UUID> getGroupIds() {
        SystemSubscriptionProperties properties = endpoint.getProperties(SystemSubscriptionProperties.class);
        Set<UUID> groupIds = properties.getGroupIds();
        if (groupIds != null && !groupIds.isEmpty()) {
            return groupIds;
        }
        // Fall back to the legacy single-group field. Email/drawer endpoints created or updated via the
        // generic POST/PUT /endpoints path populate group_id without group_ids (the MapStruct mapper
        // maps the fields one-to-one with no derivation), so reading group_ids alone would drop the
        // group and resolve the notification to the whole org instead of the targeted group.
        UUID groupId = properties.getGroupId();
        return groupId == null ? Collections.emptySet() : Set.of(groupId);
    }

    @Override
    public Set<String> getUsers() {
        return Collections.emptySet();
    }

    @Override
    public Set<String> getEmails() {
        return Collections.emptySet();
    }
}
