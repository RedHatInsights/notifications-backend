package com.redhat.cloud.notifications.processors.email;

import com.redhat.cloud.notifications.config.EngineConfig;
import com.redhat.cloud.notifications.models.Event;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class EmailPendoResolver {

    @Inject
    EngineConfig engineConfig;

    /**
     * Decides which Pendo message, if any, should be displayed in the email. Only the
     * {@link PendoMessageType} is returned; the (translatable) wording is resolved at render
     * time from the {@code pendo} message bundle in {@code common-template}.
     *
     * @return the Pendo message type to display, or {@code null} when no Pendo message applies.
     */
    public PendoMessageType getPendoMessageType(final Event event, boolean forcedEmail, boolean incidentMessage) {
        if (incidentMessage) {
            return PendoMessageType.OUTAGE;
        } else if (!isPendoMessageEnabled(event, forcedEmail)) {
            return null;
        } else {
            return PendoMessageType.GENERAL;
        }
    }

    private boolean isPendoMessageEnabled(final Event event, boolean forcedEmail) {
        // pendo message must not be shown on OCM and environment with emails only mode
        final String bundle = event.getEventType().getApplication().getBundle().getName();
        final String application = event.getEventType().getApplication().getName();
        return !EmailActorsResolver.isOCMApp(bundle, application)
                && !EmailActorsResolver.isLightwellApp(bundle, application)
                && !engineConfig.isEmailsOnlyModeEnabled() && !forcedEmail;
    }
}
