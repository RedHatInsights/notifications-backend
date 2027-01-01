package com.redhat.cloud.notifications.connector.email;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.redhat.cloud.notifications.connector.email.config.EmailConnectorConfig;
import com.redhat.cloud.notifications.connector.email.engine.InternalEngine;
import com.redhat.cloud.notifications.connector.email.model.EmailAggregation;
import com.redhat.cloud.notifications.connector.email.model.EmailNotification;
import com.redhat.cloud.notifications.connector.email.model.HandledEmailMessageDetails;
import com.redhat.cloud.notifications.connector.email.model.settings.RecipientSettings;
import com.redhat.cloud.notifications.connector.email.model.settings.User;
import com.redhat.cloud.notifications.connector.email.payload.PayloadDetails;
import com.redhat.cloud.notifications.connector.email.processors.bop.BOPManager;
import com.redhat.cloud.notifications.connector.email.processors.recipientsresolver.ExternalRecipientsResolver;
import com.redhat.cloud.notifications.connector.v2.MessageHandler;
import com.redhat.cloud.notifications.connector.v2.metrics.NotificationTags;
import com.redhat.cloud.notifications.connector.v2.models.HandledMessageDetails;
import com.redhat.cloud.notifications.qute.templates.IntegrationType;
import com.redhat.cloud.notifications.qute.templates.TemplateDefinition;
import com.redhat.cloud.notifications.qute.templates.TemplateService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.quarkus.logging.Log;
import io.smallrye.reactive.messaging.ce.IncomingCloudEventMetadata;
import io.vertx.core.json.JsonObject;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.rest.client.inject.RestClient;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static com.redhat.cloud.notifications.qute.templates.IntegrationType.EMAIL_DAILY_DIGEST_BUNDLE_AGGREGATION_TITLE;
import static com.redhat.cloud.notifications.qute.templates.IntegrationType.EMAIL_WEEKLY_DIGEST_BUNDLE_AGGREGATION_TITLE;
import static java.util.stream.Collectors.toSet;

@ApplicationScoped
public class EmailMessageHandler extends MessageHandler {

    static final String REDHAT_EMAIL_DOMAIN = "@redhat.com";
    static final String BOP_RESPONSE_TIME_METRIC = "email.bop.response.time";
    static final String RECIPIENTS_RESOLVER_RESPONSE_TIME_METRIC = "email.recipients_resolver.response.time";
    static final String SUBSCRIPTION_TYPE_DAILY = "DAILY";
    static final String SUBSCRIPTION_TYPE_WEEKLY = "WEEKLY";

    @Inject
    EmailConnectorConfig emailConnectorConfig;

    @RestClient
    InternalEngine internalEngine;

    @Inject
    TemplateService templateService;

    @Inject
    EmailAggregationProcessor emailAggregationProcessor;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    ExternalRecipientsResolver externalRecipientsResolver;

    @Inject
    BOPManager bopManager;

    @Inject
    MeterRegistry meterRegistry;

    private Timer bopResponseTimer;
    private Timer recipientsResolverResponseTimer;

    @PostConstruct
    void init() {
        bopResponseTimer = Timer.builder(BOP_RESPONSE_TIME_METRIC)
            .register(meterRegistry);
        recipientsResolverResponseTimer = Timer.builder(RECIPIENTS_RESOLVER_RESPONSE_TIME_METRIC)
            .register(meterRegistry);
    }

    @Override
    public NotificationTags extractNotificationTags(JsonObject cloudEventData) {
        JsonObject eventData = cloudEventData.getJsonObject("event_data");
        return eventData != null ? NotificationTags.fromJsonObject(eventData) : NotificationTags.UNKNOWN;
    }

    @Override
    public HandledMessageDetails handle(final IncomingCloudEventMetadata<JsonObject> incomingCloudEvent) {

        final HandledEmailMessageDetails handledMessageDetails = new HandledEmailMessageDetails();

        // Phase 1: Extract and resolve payload
        final EmailNotification emailNotification = extractPayload(incomingCloudEvent.getData(), handledMessageDetails);
        final String orgId = emailNotification.orgId();

        // Direct emails provided in the recipient settings (no associated user, hence no locale).
        final Set<String> directEmails = filterInternalOnlyEmails(extractDirectEmails(emailNotification), incomingCloudEvent.getId());
        // Internal users' emails (Red Hat employees) are gated by the fetch-internal-users toggle and,
        // when enabled, are always restricted to @redhat.com regardless of the emails-internal-only
        // toggle, since that is the defining constraint of internal users.
        if (emailConnectorConfig.isFetchInternalUsersEnabled(orgId)) {
            directEmails.addAll(filterRedhatOnlyEmails(extractInternalEmails(emailNotification), incomingCloudEvent.getId()));
        }

        final int totalRecipients;
        if (!emailNotification.isDailyDigest() && emailConnectorConfig.isLocalizedEmailsEnabled(orgId)) {
            totalRecipients = handleLocalizedInstantEmail(emailNotification, directEmails, incomingCloudEvent);
        } else {
            totalRecipients = handleSingleLocaleEmail(emailNotification, directEmails, incomingCloudEvent);
        }

        handledMessageDetails.totalRecipients = totalRecipients;
        handledMessageDetails.outcomeMessage = "Ok";
        return handledMessageDetails;
    }

    /**
     * Legacy, locale-agnostic handling: renders a single subject/body (default bundles) and sends it to every
     * recipient at once. Used for daily/weekly digests and for instant notifications when the
     * {@code localized-emails} toggle is disabled.
     */
    private int handleSingleLocaleEmail(final EmailNotification emailNotification, final Set<String> directEmails,
                                        final IncomingCloudEventMetadata<JsonObject> incomingCloudEvent) {
        final String orgId = emailNotification.orgId();

        // Phase 2: Render templates (no locale -> default bundles)
        String renderedSubject;
        String renderedBody;
        if (emailNotification.isDailyDigest()) {
            EmailAggregation emailAggregation = objectMapper.convertValue(emailNotification.eventData(), EmailAggregation.class);
            // For backward compatibility: if subscriptionType is null (old messages in Kafka), default to "DAILY"
            String subscriptionType = emailNotification.subscriptionType() != null ? emailNotification.subscriptionType() : SUBSCRIPTION_TYPE_DAILY;
            if (emailNotification.subscriptionType() == null) {
                Log.warnf("subscriptionType is null for aggregated email [orgId=%s, historyId=%s], defaulting to DAILY (backward compatibility)",
                    orgId, incomingCloudEvent.getId());
            }
            renderedSubject = renderEmailAggregationTitle(emailAggregation.bundleDisplayName(), subscriptionType);
            renderedBody = emailAggregationProcessor.aggregate(emailAggregation, orgId, renderedSubject, subscriptionType);
        } else {
            // Instant notifications: subscriptionType is not applicable (remains null)
            // Analytics/metrics should treat null subscriptionType as instant notification
            renderedBody = renderInstantEmail(emailNotification, IntegrationType.EMAIL_BODY, LocaleUtils.DEFAULT_LOCALE);
            renderedSubject = renderInstantEmail(emailNotification, IntegrationType.EMAIL_TITLE, LocaleUtils.DEFAULT_LOCALE);
        }

        // Phase 3: Resolve recipients
        Set<String> recipientsList = resolveRecipientUsers(orgId, emailNotification).stream()
            .map(User::getEmail).filter(email -> email != null && !email.isBlank())
            .map(String::toLowerCase).collect(toSet());
        recipientsList.addAll(directEmails);

        // Phase 4: Send to BOP
        if (recipientsList.isEmpty()) {
            Log.infof("Skipped Email notification because the recipients list was empty [orgId=%s, historyId=%s]",
                orgId, incomingCloudEvent.getId());
        } else {
            sendToBop(recipientsList, renderedSubject, renderedBody,
                emailNotification.emailSender(), orgId, incomingCloudEvent.getId());
        }
        return recipientsList.size();
    }

    /**
     * Locale-aware handling for instant notifications: groups recipients by their locale and renders/sends the
     * subject and body once per locale group. Direct emails (which carry no user/locale) are sent with the
     * {@link LocaleUtils#DEFAULT_LOCALE default locale}.
     */
    private int handleLocalizedInstantEmail(final EmailNotification emailNotification, final Set<String> directEmails,
                                            final IncomingCloudEventMetadata<JsonObject> incomingCloudEvent) {
        final String orgId = emailNotification.orgId();

        // Phase 3 first: resolve recipients and group their emails by locale (rendering depends on the locale).
        // An email is added to a single locale group only, so a recipient that appears both as a resolved
        // user and as a direct email is not sent the notification twice.
        Map<Locale, Set<String>> emailsByLocale = new HashMap<>();
        Set<String> seenEmails = new HashSet<>();

        // Resolved users carry a known locale, so they take precedence over direct emails.
        for (User user : resolveRecipientUsers(orgId, emailNotification)) {
            String email = user.getEmail();
            if (email == null || email.isBlank()) {
                continue;
            }
            // Normalize to lower case so dedup against direct/internal emails is case-insensitive.
            email = email.toLowerCase();
            if (!seenEmails.add(email)) {
                continue;
            }
            Locale locale = LocaleUtils.toLocale(user.getLocaleCode());
            emailsByLocale.computeIfAbsent(locale, l -> new HashSet<>()).add(email);
        }

        // Direct emails have no associated user (hence no locale) -> default locale, unless they are already
        // covered by a resolved user.
        for (String email : directEmails) {
            if (seenEmails.add(email)) {
                emailsByLocale.computeIfAbsent(LocaleUtils.DEFAULT_LOCALE, l -> new HashSet<>()).add(email);
            }
        }

        if (emailsByLocale.isEmpty()) {
            Log.infof("Skipped Email notification because the recipients list was empty [orgId=%s, historyId=%s]",
                orgId, incomingCloudEvent.getId());
            return 0;
        }

        // Phase 2 + 4 per locale group: render with the group's locale, then send.
        Set<String> distinctRecipients = new HashSet<>();
        for (Map.Entry<Locale, Set<String>> entry : emailsByLocale.entrySet()) {
            Locale locale = entry.getKey();
            Set<String> recipients = entry.getValue();
            String renderedBody = renderInstantEmail(emailNotification, IntegrationType.EMAIL_BODY, locale);
            String renderedSubject = renderInstantEmail(emailNotification, IntegrationType.EMAIL_TITLE, locale);
            sendToBop(recipients, renderedSubject, renderedBody,
                emailNotification.emailSender(), orgId, incomingCloudEvent.getId());
            distinctRecipients.addAll(recipients);
        }
        return distinctRecipients.size();
    }

    EmailNotification extractPayload(final JsonObject cloudEventData, final HandledEmailMessageDetails handledMessageDetails) {
        String payloadId = cloudEventData.getString(PayloadDetails.PAYLOAD_DETAILS_ID_KEY);
        JsonObject dataToProcess = cloudEventData;

        if (payloadId != null) {
            try {
                UUID.fromString(payloadId);
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("Invalid payload ID format (expected UUID): " + payloadId, e);
            }
            handledMessageDetails.payloadId = payloadId;
            PayloadDetails payloadDetails = internalEngine.getPayloadDetails(payloadId);
            if (payloadDetails == null || payloadDetails.contents() == null) {
                throw new IllegalStateException("Engine returned null payload for ID: " + payloadId);
            }
            Log.debugf("Received payload from engine %s", payloadDetails);
            try {
                dataToProcess = new JsonObject(payloadDetails.contents());
            } catch (io.vertx.core.json.DecodeException e) {
                throw new IllegalStateException("Engine returned invalid JSON payload for ID: " + payloadId, e);
            }
            // Restore org_id and endpoint_id into the incoming cloud event data so
            // OutgoingCloudEventBuilder can log them correctly (it re-parses this object).
            String restoredOrgId = dataToProcess.getString("org_id");
            if (restoredOrgId != null) {
                cloudEventData.put("org_id", restoredOrgId);
            }
            Object restoredEndpointId = dataToProcess.getValue("endpoint_id");
            if (restoredEndpointId != null) {
                cloudEventData.put("endpoint_id", String.valueOf(restoredEndpointId));
            }
        }

        try {
            return dataToProcess.mapTo(EmailNotification.class);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Failed to parse email notification" + (payloadId != null ? " for payload ID: " + payloadId : ""), e);
        }
    }

    private String renderInstantEmail(EmailNotification emailNotification, IntegrationType integrationType, Locale locale) {
        Map<String, Object> additionalContext = new HashMap<>();
        additionalContext.put("environment", emailNotification.eventData().get("environment"));
        additionalContext.put("pendo_type", emailNotification.eventData().get("pendo_type"));
        additionalContext.put("ignore_user_preferences", emailNotification.eventData().get("ignore_user_preferences"));
        additionalContext.put("action", emailNotification.eventData());
        additionalContext.put("source", emailNotification.eventData().get("source"));

        String bundle = requireEventDataField(emailNotification, "bundle");
        String application = requireEventDataField(emailNotification, "application");
        String eventType = requireEventDataField(emailNotification, "event_type");
        boolean useBetaTemplate = emailConnectorConfig.isUseBetaTemplatesEnabled(
            emailNotification.orgId(), bundle, application, eventType);

        TemplateDefinition templateDefinition = new TemplateDefinition(
            integrationType, bundle, application, eventType, useBetaTemplate);
        return templateService.renderTemplateWithCustomDataMap(templateDefinition, additionalContext, locale);
    }

    private String renderEmailAggregationTitle(String bundleDisplayName, String subscriptionType) {
        IntegrationType integrationType = SUBSCRIPTION_TYPE_WEEKLY.equals(subscriptionType)
            ? EMAIL_WEEKLY_DIGEST_BUNDLE_AGGREGATION_TITLE
            : EMAIL_DAILY_DIGEST_BUNDLE_AGGREGATION_TITLE;

        TemplateDefinition templateDefinition = new TemplateDefinition(integrationType, null, null, null);
        Map<String, Object> mapDataTitle = Map.of("source", Map.of("bundle", Map.of("display_name", bundleDisplayName)));
        return templateService.renderTemplateWithCustomDataMap(templateDefinition, mapDataTitle);
    }

    private Set<String> extractDirectEmails(EmailNotification emailNotification) {
        return emailNotification.recipientSettings().stream()
            .filter(settings -> settings.getEmails() != null)
            .flatMap(settings -> settings.getEmails().stream())
            .filter(email -> email != null && !email.isBlank())
            // Emails are case-insensitive: normalize to lower case so the same address provided in a
            // different case (here or as a resolved user's email) is deduplicated rather than sent twice.
            .map(email -> email.trim().toLowerCase())
            .collect(Collectors.toCollection(HashSet::new));
    }

    private Set<String> extractInternalEmails(EmailNotification emailNotification) {
        return emailNotification.recipientSettings().stream()
            .filter(settings -> settings.getInternalEmails() != null)
            .flatMap(settings -> settings.getInternalEmails().stream())
            .filter(email -> email != null && !email.isBlank())
            // See extractDirectEmails: normalize to lower case for case-insensitive deduplication.
            .map(email -> email.trim().toLowerCase())
            .collect(Collectors.toCollection(HashSet::new));
    }

    private Set<User> resolveRecipientUsers(String orgId, EmailNotification emailNotification) {
        // Internal users' emails are delivered directly by this connector (see extractInternalEmails),
        // not resolved by the recipients resolver. A block that targets internal emails but carries no
        // org-user targeting (no users, no group and no internal usernames) has nothing for the resolver
        // to resolve; sending it would make it fall through the resolver's "empty users = whole org"
        // path and notify the entire org. Such blocks are excluded here so only their internal emails
        // are notified.
        Set<RecipientSettings> resolverSettings = emailNotification.recipientSettings().stream()
            .filter(settings -> !isInternalEmailOnlyBlock(settings))
            .collect(Collectors.toCollection(HashSet::new));

        Timer.Sample recipientsResolverResponseTimeMetric = Timer.start(meterRegistry);
        Set<User> recipients = externalRecipientsResolver.recipientUsers(
                orgId,
                resolverSettings,
                new HashSet<>(emailNotification.subscribers()),
                new HashSet<>(emailNotification.unsubscribers()),
                emailNotification.subscribedByDefault(),
                emailNotification.recipientsAuthorizationCriterion());
        recipientsResolverResponseTimeMetric.stop(recipientsResolverResponseTimer);
        return recipients;
    }

    /**
     * A block is "internal-email only" when it targets internal users by email but has nothing the
     * recipients resolver can resolve: no org users, no group and no internal usernames. Its internal
     * emails are handled directly by this connector, so it must not be sent to the resolver.
     */
    static boolean isInternalEmailOnlyBlock(RecipientSettings settings) {
        boolean hasInternalEmails = settings.getInternalEmails() != null && !settings.getInternalEmails().isEmpty();
        boolean hasNoResolverTarget = (settings.getUsers() == null || settings.getUsers().isEmpty())
            && settings.getEffectiveGroupIds().isEmpty()
            && (settings.getInternalUsernames() == null || settings.getInternalUsernames().isEmpty());
        return hasInternalEmails && hasNoResolverTarget;
    }

    private Set<String> filterInternalOnlyEmails(Set<String> emails, String historyId) {
        if (emailConnectorConfig.isEmailsInternalOnlyEnabled()) {
            return filterRedhatOnlyEmails(emails, historyId);
        }
        return emails;
    }

    /**
     * Removes any email address that is not under the {@value #REDHAT_EMAIL_DOMAIN} domain. Unlike
     * {@link #filterInternalOnlyEmails}, this always filters, regardless of the emails-internal-only
     * toggle, and is used for internal users' emails whose @redhat.com restriction is intrinsic.
     */
    private Set<String> filterRedhatOnlyEmails(Set<String> emails, String historyId) {
        Set<String> forbiddenEmail = emails.stream()
            .filter(email -> email == null || !email.trim().toLowerCase().endsWith(REDHAT_EMAIL_DOMAIN))
            .collect(Collectors.toSet());
        if (!forbiddenEmail.isEmpty()) {
            Log.warnf(" %s emails are forbidden for message historyId: %s ", forbiddenEmail, historyId);
        }
        emails.removeAll(forbiddenEmail);
        return emails;
    }

    private void sendToBop(Set<String> recipientsList, String subject, String body,
                           String sender, String orgId, String historyId) {
        List<List<String>> packedRecipients = partition(recipientsList,
            emailConnectorConfig.getMaxRecipientsPerEmail() - 1);

        for (int i = 0; i < packedRecipients.size(); i++) {
            Timer.Sample bopResponseTimeMetric = Timer.start(meterRegistry);
            bopManager.sendToBop(packedRecipients.get(i), subject, body, sender);
            bopResponseTimeMetric.stop(bopResponseTimer);
            Log.infof("Sent Email notification %d/%d [orgId=%s, historyId=%s]",
                i + 1, packedRecipients.size(), orgId, historyId);
        }
    }

    private static String requireEventDataField(EmailNotification emailNotification, String fieldName) {
        Object value = emailNotification.eventData().get(fieldName);
        if (value == null) {
            throw new IllegalStateException("Missing required field '" + fieldName + "' in event data");
        }
        return value.toString();
    }

    static List<List<String>> partition(Set<String> collection, int n) {
        AtomicInteger counter = new AtomicInteger();
        return collection.stream()
            .collect(Collectors.groupingBy(it -> counter.getAndIncrement() / n))
            .values().stream().toList();
    }
}
