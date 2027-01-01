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
        // Matches the engine: ignorePreferences is deprecated and force-mapped to false (RHCLOUD-51845).
        return false;
    }

    @Override
    public UUID getGroupId() {
        return endpoint.getProperties(SystemSubscriptionProperties.class).getGroupId();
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
