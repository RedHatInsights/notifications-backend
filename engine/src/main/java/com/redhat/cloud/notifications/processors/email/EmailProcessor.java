package com.redhat.cloud.notifications.processors.email;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.redhat.cloud.notifications.Severity;
import com.redhat.cloud.notifications.config.EngineConfig;
import com.redhat.cloud.notifications.db.repositories.SubscriptionRepository;
import com.redhat.cloud.notifications.models.Endpoint;
import com.redhat.cloud.notifications.models.Environment;
import com.redhat.cloud.notifications.models.Event;
import com.redhat.cloud.notifications.processors.ConnectorSender;
import com.redhat.cloud.notifications.processors.SystemEndpointTypeProcessor;
import com.redhat.cloud.notifications.processors.email.connector.dto.EmailNotification;
import com.redhat.cloud.notifications.processors.email.connector.dto.RecipientSettings;
import com.redhat.cloud.notifications.qute.templates.IntegrationType;
import com.redhat.cloud.notifications.qute.templates.TemplateDefinition;
import com.redhat.cloud.notifications.qute.templates.TemplateService;
import com.redhat.cloud.notifications.transformers.BaseTransformer;
import com.redhat.cloud.notifications.utils.RecipientsAuthorizationCriterionExtractor;
import io.quarkus.logging.Log;
import io.vertx.core.json.JsonObject;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.redhat.cloud.notifications.models.SubscriptionType.INSTANT;

@ApplicationScoped
public class EmailProcessor extends SystemEndpointTypeProcessor {
    @Inject
    ConnectorSender connectorSender;

    @Inject
    EmailActorsResolver emailActorsResolver;

    @Inject
    EmailPendoResolver emailPendoResolver;

    @Inject
    TemplateService quteTemplateService;

    @Inject
    SubscriptionRepository subscriptionRepository;

    @Inject
    RecipientsAuthorizationCriterionExtractor recipientsAuthorizationCriterionExtractor;

    @Inject
    Environment environment;

    @Inject
    BaseTransformer baseTransformer;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    EngineConfig engineConfig;

    @Override
    public void process(final Event event, final List<Endpoint> endpoints) {

        final TemplateDefinition bodyTemplateDefinition = new TemplateDefinition(
            IntegrationType.EMAIL_BODY,
            event.getEventType().getApplication().getBundle().getName(),
            event.getEventType().getApplication().getName(),
            event.getEventType().getName());

        final TemplateDefinition subjectTemplateDefinition = new TemplateDefinition(
            IntegrationType.EMAIL_TITLE,
            event.getEventType().getApplication().getBundle().getName(),
            event.getEventType().getApplication().getName(),
            event.getEventType().getName());

        if (!quteTemplateService.isValidTemplateDefinition(subjectTemplateDefinition) ||
            !quteTemplateService.isValidTemplateDefinition(bodyTemplateDefinition)) {
            Log.infof("[event_uuid: %s] The event was skipped because there were no suitable templates for its event type %s", event.getId(), event.getEventType().getName());
            return;
        }

        Set<String> subscribers;
        Set<String> unsubscribers;

        Optional<Severity> eventSeverity = Optional.empty();
        if (engineConfig.isIncludeSeverityToFilterRecipientsEnabled(event.getOrgId(), event.getApplicationId())) {
            eventSeverity = Optional.ofNullable(event.getSeverity());
        }

        if (event.getEventType().isSubscribedByDefault()) {
            subscribers = Collections.emptySet();
            unsubscribers = Set.copyOf(subscriptionRepository.getUnsubscribers(event.getOrgId(), event.getEventType().getId(), INSTANT, eventSeverity));
        } else {
            subscribers = Set.copyOf(subscriptionRepository.getSubscribers(event.getOrgId(), event.getEventType().getId(), INSTANT, eventSeverity));
            unsubscribers = Collections.emptySet();
        }

        if (endpoints.isEmpty()) {
            Log.warnf("Unable to send email for event %s org %s: no email endpoint provided",
                event.getId(), event.getOrgId());
            return;
        }

        final Set<RecipientSettings> recipientSettings = this.extractAndTransformRecipientSettings(event, endpoints);

        /*
         * When:
         * - the event type is NOT subscribed by default
         * - the user preferences are NOT ignored
         * - there are no subscribers to the event type
         * Then, there's no need to further process the recipient settings because no email will be sent from them.
         */
        recipientSettings.removeIf(settings -> !event.getEventType().isSubscribedByDefault() && !settings.isIgnoreUserPreferences() && subscribers.isEmpty()
            && !hasInternalRecipients(settings));

        // If we removed all recipient settings, it means no email will be sent from the event and we can exit this method.
        if (recipientSettings.isEmpty()) {
            Log.debugf("[event_uuid: %s] The event was skipped because there were no subscribers for it and user preferences are not ignored", event.getId());
            return;
        }

        final boolean ignoreUserPreferences = recipientSettings.stream().filter(RecipientSettings::isIgnoreUserPreferences).count() > 0;

        // we don't want to include outage pendo message this time
        PendoMessageType pendoMessageType = emailPendoResolver.getPendoMessageType(event, ignoreUserPreferences, false);

        Map<String, Object> eventData = convertEventAsDataMap(event, pendoMessageType, ignoreUserPreferences);

        // Prepare all the data to be sent to the connector.
        final EmailNotification emailNotification = new EmailNotification(
            emailActorsResolver.getEmailSender(event),
            event.getOrgId(),
            recipientSettings,
            subscribers,
            unsubscribers,
            event.getEventType().isSubscribedByDefault(),
            recipientsAuthorizationCriterionExtractor.extract(event),
            eventData,
            false,
            INSTANT
        );

        Log.debugf("[org_id: %s] Sending email notification to connector", emailNotification);

        final JsonObject payload = JsonObject.mapFrom(emailNotification);

        // We need to send an endpoint to connectorSender only to find the right connector
        // and create a notifications history entry.
        // Endpoint restrictions will be evaluated from payload content (recipientSettings)
        final Endpoint endpoint = endpoints.getFirst();

        connectorSender.send(event, endpoint, payload);
    }

    /**
     * A recipient block that targets internal users (Red Hat employees) by internal username or
     * internal email must be delivered regardless of whether any org user subscribed: internal users
     * are not org members and have no subscriptions. Such blocks are therefore kept even when the
     * subscription gate above would otherwise drop them for having no subscribers.
     */
    private static boolean hasInternalRecipients(RecipientSettings settings) {
        return (settings.getInternalUsernames() != null && !settings.getInternalUsernames().isEmpty())
            || (settings.getInternalEmails() != null && !settings.getInternalEmails().isEmpty());
    }

    protected Map<String, Object> convertEventAsDataMap(Event event, PendoMessageType pendoMessageType, boolean ignoreUserPreferences) {
        JsonObject data = baseTransformer.toJsonObject(event);
        data.put("environment", JsonObject.mapFrom(environment));
        data.put("pendo_type", pendoMessageType == null ? null : pendoMessageType.name());
        data.put("ignore_user_preferences", ignoreUserPreferences);
        data.put("orgId", event.getOrgId());

        Map<String, Object> dataAsMap;
        try {
            dataAsMap = objectMapper.readValue(data.encode(), Map.class);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Instant email notification data transformation failed", e);
        }
        return dataAsMap;
    }
}
