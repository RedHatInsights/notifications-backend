package com.redhat.cloud.notifications.recipients.request;

import com.redhat.cloud.event.core.v1.Recipients;
import com.redhat.cloud.notifications.events.EventWrapper;
import com.redhat.cloud.notifications.ingress.Action;
import com.redhat.cloud.notifications.ingress.InternalUsers;
import com.redhat.cloud.notifications.models.NotificationsConsoleCloudEvent;
import com.redhat.cloud.notifications.recipients.RecipientSettings;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public class ActionRecipientSettings extends RecipientSettings {

    private final boolean adminsOnly;
    private final boolean ignorePreferences;
    private final Set<String> users;
    private final Set<String> emails;
    private final Set<String> internalUsernames;
    private final Set<String> internalEmails;

    public ActionRecipientSettings(boolean adminsOnly, boolean ignorePreferences, Collection<String> users, Collection<String> emails) {
        this(adminsOnly, ignorePreferences, users, emails, Collections.emptySet(), Collections.emptySet());
    }

    public ActionRecipientSettings(boolean adminsOnly, boolean ignorePreferences, Collection<String> users, Collection<String> emails,
                                   Collection<String> internalUsernames, Collection<String> internalEmails) {
        this.adminsOnly = adminsOnly;
        this.ignorePreferences = ignorePreferences;
        this.users = Set.copyOf(users);
        this.emails = Set.copyOf(emails);
        this.internalUsernames = internalUsernames == null ? Collections.emptySet() : Set.copyOf(internalUsernames);
        this.internalEmails = internalEmails == null ? Collections.emptySet() : Set.copyOf(internalEmails);
    }

    @Override
    public boolean isOnlyAdmins() {
        return this.adminsOnly;
    }

    @Override
    public boolean isIgnoreUserPreferences() {
        return this.ignorePreferences;
    }

    @Override
    public Set<UUID> getGroupIds() {
        return Collections.emptySet();
    }

    @Override
    public Set<String> getUsers() {
        return users;
    }

    @Override
    public Set<String> getEmails() {
        return emails;
    }

    @Override
    public Set<String> getInternalUsernames() {
        return internalUsernames;
    }

    @Override
    public Set<String> getInternalEmails() {
        return internalEmails;
    }

    public static List<ActionRecipientSettings> fromEventWrapper(EventWrapper<?, ?> eventWrapper) {
        if (eventWrapper.getEvent() instanceof Action) {
            return ((Action) eventWrapper.getEvent())
                    .getRecipients()
                    .stream()
                    .map(r -> new ActionRecipientSettings(r.getOnlyAdmins(), r.getIgnoreUserPreferences(), r.getUsers(), r.getEmails(),
                            internalUsernames(r.getInternalUsers()), internalEmails(r.getInternalUsers())))
                    .collect(Collectors.toList());
        } else if (eventWrapper.getEvent() instanceof NotificationsConsoleCloudEvent cloudEvent) {
            Optional<Recipients> recipients = cloudEvent.getRecipients();
            if (recipients.isPresent()) {
                return List.of(new ActionRecipientSettings(
                        recipients.get().getOnlyAdmins(),
                        recipients.get().getIgnoreUserPreferences(),
                        Arrays.asList(recipients.get().getUsers()),
                        Arrays.asList(recipients.get().getEmails())
                ));
            }
        }

        return Collections.emptyList();
    }

    private static Set<String> internalUsernames(InternalUsers internalUsers) {
        if (internalUsers == null || internalUsers.getUsernames() == null) {
            return Collections.emptySet();
        }
        return Set.copyOf(internalUsers.getUsernames());
    }

    private static Set<String> internalEmails(InternalUsers internalUsers) {
        if (internalUsers == null || internalUsers.getEmails() == null) {
            return Collections.emptySet();
        }
        return Set.copyOf(internalUsers.getEmails());
    }
}
