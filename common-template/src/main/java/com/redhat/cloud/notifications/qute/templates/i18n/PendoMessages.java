package com.redhat.cloud.notifications.qute.templates.i18n;

import io.quarkus.qute.i18n.Message;
import io.quarkus.qute.i18n.MessageBundle;

@MessageBundle("pendo")
public interface PendoMessages {

    @Message("Did you know?")
    String generalTitle();

    @Message("You can also receive notifications on tools like Slack, Microsoft Teams, Google Chat, and more! Go to Integrations to set those up.")
    String generalMessage();

    @Message("Go to Integrations")
    String generalLinkLabel();

    @Message("Outage notice")
    String outageTitle();

    @Message("Between Aug 22, 07:19 AM UTC and Aug 26, 12:47 PM UTC, the notifications email service experienced an outage. This email was delayed from that time period.")
    String outageMessage();
}
