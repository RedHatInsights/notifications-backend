package com.redhat.cloud.notifications.processors.email;

/**
 * Identifies which Pendo message, if any, should be displayed in an email.
 * <p>
 * Only the type is carried through the Kafka payload to the email connector. The actual
 * (translatable) title and body are resolved at render time from the {@code pendo} Qute
 * message bundle in the {@code common-template} module, so they can be localized per recipient.
 * The {@link #name()} of each value must match the literals used in the email templates
 * (e.g. {@code {#if pendo_type == 'OUTAGE'}}).
 */
public enum PendoMessageType {
    GENERAL,
    OUTAGE;
}
