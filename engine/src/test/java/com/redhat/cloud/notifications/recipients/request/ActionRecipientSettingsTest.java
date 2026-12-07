package com.redhat.cloud.notifications.recipients.request;

import com.redhat.cloud.notifications.events.EventWrapperAction;
import com.redhat.cloud.notifications.ingress.Action;
import com.redhat.cloud.notifications.ingress.InternalUsers;
import com.redhat.cloud.notifications.ingress.Recipient;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActionRecipientSettingsTest {

    private static Action buildAction(Recipient recipient) {
        Action action = new Action();
        action.setBundle("bundle");
        action.setApplication("application");
        action.setEventType("event-type");
        action.setRecipients(List.of(recipient));
        return action;
    }

    @Test
    void fromEventWrapperExtractsInternalUsers() {
        InternalUsers internalUsers = new InternalUsers();
        internalUsers.setUsernames(List.of("rhuser1", "rhuser2"));
        internalUsers.setEmails(List.of("rh@redhat.com"));

        Recipient recipient = new Recipient();
        recipient.setOnlyAdmins(false);
        recipient.setIgnoreUserPreferences(false);
        recipient.setUsers(List.of("orguser"));
        recipient.setEmails(List.of("direct@example.com"));
        recipient.setInternalUsers(internalUsers);

        List<ActionRecipientSettings> settings = ActionRecipientSettings.fromEventWrapper(new EventWrapperAction(buildAction(recipient)));

        assertEquals(1, settings.size());
        assertEquals(Set.of("rhuser1", "rhuser2"), settings.get(0).getInternalUsernames());
        assertEquals(Set.of("rh@redhat.com"), settings.get(0).getInternalEmails());
    }

    @Test
    void fromEventWrapperHandlesMissingInternalUsers() {
        Recipient recipient = new Recipient();
        recipient.setOnlyAdmins(false);
        recipient.setIgnoreUserPreferences(false);
        recipient.setUsers(List.of("orguser"));
        recipient.setEmails(List.of());

        List<ActionRecipientSettings> settings = ActionRecipientSettings.fromEventWrapper(new EventWrapperAction(buildAction(recipient)));

        assertEquals(1, settings.size());
        assertTrue(settings.get(0).getInternalUsernames().isEmpty());
        assertTrue(settings.get(0).getInternalEmails().isEmpty());
    }
}
