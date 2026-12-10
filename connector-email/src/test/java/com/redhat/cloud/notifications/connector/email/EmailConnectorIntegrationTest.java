package com.redhat.cloud.notifications.connector.email;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.redhat.cloud.notifications.MockServerLifecycleManager;
import com.redhat.cloud.notifications.connector.email.config.EmailConnectorConfig;
import com.redhat.cloud.notifications.connector.email.model.EmailNotification;
import com.redhat.cloud.notifications.connector.email.model.aggregation.ApplicationAggregatedData;
import com.redhat.cloud.notifications.connector.email.model.settings.RecipientSettings;
import com.redhat.cloud.notifications.connector.email.model.settings.User;
import com.redhat.cloud.notifications.connector.email.processors.bop.BOPManager;
import com.redhat.cloud.notifications.connector.v2.BaseConnectorIntegrationTest;
import com.redhat.cloud.notifications.qute.templates.TemplateService;
import helpers.TestHelpers;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.redhat.cloud.notifications.connector.email.CloudEventHistoryBuilder.TOTAL_RECIPIENTS_KEY;
import static com.redhat.cloud.notifications.connector.v2.metrics.ConnectorMetrics.INTEGRATION_TIME_TIMER_NAME;
import static com.redhat.cloud.notifications.connector.v2.metrics.ConnectorMetrics.SENT_COUNTER_NAME;
import static com.redhat.cloud.notifications.connector.v2.metrics.ConnectorMetrics.TAG_APPLICATION;
import static com.redhat.cloud.notifications.connector.v2.metrics.ConnectorMetrics.TAG_BUNDLE;
import static com.redhat.cloud.notifications.connector.v2.metrics.ConnectorMetrics.TAG_CONNECTOR;
import static com.redhat.cloud.notifications.connector.v2.metrics.ConnectorMetrics.TAG_EVENT_TYPE;
import static email.TestAdvisorTemplate.JSON_ADVISOR_DEFAULT_AGGREGATION_CONTEXT;
import static email.TestInventoryTemplate.JSON_INVENTORY_DEFAULT_AGGREGATION_CONTEXT;
import static email.TestPatchTemplate.JSON_PATCH_DEFAULT_AGGREGATION_CONTEXT;
import static email.TestResourceOptimizationTemplate.JSON_RESOURCE_OPTIMIZATION_DEFAULT_AGGREGATION_CONTEXT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@QuarkusTest
@QuarkusTestResource(TestLifecycleManager.class)
class EmailConnectorIntegrationTest extends BaseConnectorIntegrationTest {

    private static final String PATCH_TEST_EVENT = "{\"account_id\":\"\",\"application\":\"patch\",\"bundle\":\"rhel\",\"context\":{\"system_check_in\":\"2022-08-03T15:22:42.199046\",\"start_time\":\"2022-08-03T15:22:42.199046\",\"patch\":{\"Alpha\":[\"advA\",\"advB\",\"advC\"],\"Roman\":[\"advI\",\"advII\",\"advIII\"],\"Numerical\":[\"adv1\",\"adv2\"]}},\"event_type\":\"new-advisory\",\"events\":[{\"metadata\":{},\"payload\":{\"advisory_name\":\"name 1\",\"synopsis\":\"synopsis 1\"}},{\"metadata\":{},\"payload\":{\"advisory_name\":\"name 2\",\"synopsis\":\"synopsis 2\"}}],\"orgId\":\"default-org-id\",\"timestamp\":\"2022-10-03T15:22:13.000000025\",\"severity\":\"MODERATE\",\"source\":{\"application\":{\"display_name\":\"Patch\"},\"bundle\":{\"display_name\":\"Red Hat Enterprise Linux\"},\"event_type\":{\"display_name\":\"New Advisory\"}},\"environment\":{\"url\":\"https://localhost\",\"ocmUrl\":\"https://localhost\"},\"pendo_type\":null,\"ignore_user_preferences\":true}";

    @InjectSpy
    EmailConnectorConfig emailConnectorConfig;

    @Inject
    ObjectMapper objectMapper;

    @InjectSpy
    BOPManager bopManager;

    @Inject
    TemplateService templateService;

    @Override
    protected JsonObject buildIncomingPayload(String targetUrl) {
        return buildEmailPayload(buildInstantEmailContext(), false, null);
    }

    @Override
    protected String getConnectorSpecificTargetUrl() {
        return getMockServerUrl();
    }

    private void setupMocks(Integer recipientsStatus, String recipientsBody, Integer bopStatus, Integer delayMs) {
        MockServerLifecycleManager.getClient().resetAll();

        if (recipientsStatus != null) {
            var responseBuilder = aResponse()
                .withStatus(recipientsStatus)
                .withHeader("Content-Type", "application/json")
                .withBody(recipientsBody != null ? recipientsBody : "");

            if (delayMs != null && delayMs > 0) {
                responseBuilder.withFixedDelay(delayMs);
            }

            MockServerLifecycleManager.getClient().stubFor(
                put(urlEqualTo("/internal/notifications/v1/recipients-resolver"))
                    .willReturn(responseBuilder)
            );
        }

        if (bopStatus != null) {
            var responseBuilder = aResponse()
                .withStatus(bopStatus)
                .withHeader("Content-Type", "application/json");

            if (delayMs != null && delayMs > 0) {
                responseBuilder.withFixedDelay(delayMs);
            }

            MockServerLifecycleManager.getClient().stubFor(
                post(urlEqualTo("/v1/sendEmails"))
                    .willReturn(responseBuilder)
            );
        }
    }

    @Test
    void testEmptyRecipients() {
        setupMocks(200, "[]", 200, null);

        JsonObject payload = buildEmailPayload(buildInstantEmailContext(), false, null);
        String cloudEventId = sendCloudEventMessage(payload);

        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertTrue(data.getBoolean("successful"));
        assertEquals(0, data.getJsonObject("details").getInteger(TOTAL_RECIPIENTS_KEY));

        assertMetricsIncrement(1, 0);
        assertHandlerDurationTimerRecorded(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testWithRecipients(boolean emailsInternalOnlyEnabled) throws Exception {
        try {
            emailConnectorConfig.setEmailsInternalOnlyEnabled(emailsInternalOnlyEnabled);
            Set<User> users = TestUtils.createUsers("user-1", "user-2", "user-3", "user-4", "user-5", "user-6", "user-7");
            String strUsers = objectMapper.writeValueAsString(users);
            setupMocks(200, strUsers, 200, null);

            Set<String> additionalEmails = Set.of("redhat_user@redhat.com", "external_user@noway.com");
            int usersAndRecipientsTotalNumber = users.size() + additionalEmails.size();

            JsonObject payload = buildEmailPayload(buildInstantEmailContext(), false, additionalEmails);
            String cloudEventId = sendCloudEventMessage(payload);

            JsonObject data = waitForOutgoingMessage(cloudEventId);
            assertTrue(data.getBoolean("successful"));

            @SuppressWarnings("unchecked")
            final ArgumentCaptor<List<String>> listCaptor = ArgumentCaptor.forClass((Class) List.class);
            verify(bopManager, times(3))
                .sendToBop(listCaptor.capture(), anyString(), anyString(), anyString());

            checkRecipientsAndHistory(usersAndRecipientsTotalNumber, listCaptor.getAllValues(), data, emailsInternalOnlyEnabled, "external_user@noway.com");

            assertMetricsIncrement(1, 0);
            assertHandlerDurationTimerRecorded(1);
        } finally {
            emailConnectorConfig.setEmailsInternalOnlyEnabled(false);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testWithRecipientsForDailyDigest(boolean emailsInternalOnlyEnabled) throws Exception {
        try {
            emailConnectorConfig.setEmailsInternalOnlyEnabled(emailsInternalOnlyEnabled);
            Set<User> users = TestUtils.createUsers("user-1", "user-2", "user-3", "user-4", "user-5", "user-6", "user-7");
            String strUsers = objectMapper.writeValueAsString(users);
            setupMocks(200, strUsers, 200, null);

            Set<String> additionalEmails = Set.of("redhat_user@redhat.com", "external_user@noway.com");
            int usersAndRecipientsTotalNumber = users.size() + additionalEmails.size();

            JsonObject payload = buildEmailPayload(buildRhelDailyDigestEmailContext(), true, additionalEmails);
            String cloudEventId = sendCloudEventMessage(payload);

            JsonObject data = waitForOutgoingMessage(cloudEventId);
            assertTrue(data.getBoolean("successful"));

            @SuppressWarnings("unchecked")
            final ArgumentCaptor<List<String>> listCaptor = ArgumentCaptor.forClass((Class) List.class);
            verify(bopManager, times(3))
                .sendToBop(listCaptor.capture(), anyString(), anyString(), anyString());

            checkRecipientsAndHistory(usersAndRecipientsTotalNumber, listCaptor.getAllValues(), data, emailsInternalOnlyEnabled, "external_user@noway.com");

            assertMetricsIncrement(1, 0);
            assertHandlerDurationTimerRecorded(1);
        } finally {
            emailConnectorConfig.setEmailsInternalOnlyEnabled(false);
        }
    }

    @Test
    void testBackwardCompatibilityDailyDigestWithoutSubscriptionType() throws Exception {
        // This test simulates processing old aggregation messages in Kafka that were created
        // before the subscription_type field was added. The connector should default to DAILY behavior.
        Set<User> users = TestUtils.createUsers("user-1", "user-2", "user-3");
        String strUsers = objectMapper.writeValueAsString(users);
        setupMocks(200, strUsers, 200, null);

        Set<String> additionalEmails = Set.of("test@redhat.com");
        int usersAndRecipientsTotalNumber = users.size() + additionalEmails.size();

        // Build payload without subscription_type field (simulating old messages in Kafka)
        RecipientSettings recipientSettings = new RecipientSettings(false, false, null, null, additionalEmails);
        EmailNotification emailNotification = new EmailNotification(
            "Not used",
            "123456",
            List.of(recipientSettings),
            new ArrayList<>(),
            new ArrayList<>(),
            false,
            null,
            buildRhelDailyDigestEmailContext(),
            true,
            null  // subscription_type is null (backward compatibility)
        );
        JsonObject payload = JsonObject.mapFrom(emailNotification);

        String cloudEventId = sendCloudEventMessage(payload);

        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertTrue(data.getBoolean("successful"), "Processing should succeed even without subscription_type field");

        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<String>> listCaptor = ArgumentCaptor.forClass((Class) List.class);
        verify(bopManager, times(2))
            .sendToBop(listCaptor.capture(), anyString(), anyString(), anyString());

        checkRecipientsAndHistory(usersAndRecipientsTotalNumber, listCaptor.getAllValues(), data, false, "test@redhat.com");

        assertMetricsIncrement(1, 0);
        assertHandlerDurationTimerRecorded(1);
    }

    @Test
    void testInternalEmailsAreAlwaysRestrictedToRedhatEvenWhenInternalOnlyToggleOff() throws Exception {
        // The emails-internal-only toggle is OFF: a regular direct email keeps whatever domain it has,
        // but internal users' emails are still restricted to @redhat.com (intrinsic to the feature).
        emailConnectorConfig.setEmailsInternalOnlyEnabled(false);
        // The internal-users feature is enabled for this org.
        doReturn(true).when(emailConnectorConfig).isFetchInternalUsersEnabled(anyString());
        // Resolver returns no org users; only the direct / internal emails should be delivered.
        setupMocks(200, "[]", 200, 0);

        RecipientSettings recipientSettings = new RecipientSettings(false, false, null, null,
            Set.of("regular-external@partner.com"),
            Set.of("rhuser1"), Set.of("internal@redhat.com", "external-internal@notredhat.com"));
        EmailNotification emailNotification = new EmailNotification(
            "Not used",
            "123456",
            List.of(recipientSettings),
            new ArrayList<>(),
            new ArrayList<>(),
            false,
            null,
            buildInstantEmailContext(),
            false,
            "INSTANT"
        );
        JsonObject payload = JsonObject.mapFrom(emailNotification);

        String cloudEventId = sendCloudEventMessage(payload);
        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertTrue(data.getBoolean("successful"));

        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<String>> listCaptor = ArgumentCaptor.forClass((Class) List.class);
        verify(bopManager, times(1))
            .sendToBop(listCaptor.capture(), anyString(), anyString(), anyString());

        Set<String> receivedEmails = new HashSet<>();
        listCaptor.getAllValues().forEach(receivedEmails::addAll);
        // Regular direct email is kept (toggle off); the internal @redhat.com email is kept; the
        // non-@redhat.com internal email is filtered out unconditionally.
        assertEquals(Set.of("regular-external@partner.com", "internal@redhat.com"), receivedEmails);
        assertEquals(2, data.getJsonObject("details").getInteger(TOTAL_RECIPIENTS_KEY));
    }

    @Test
    void testInternalEmailsAreNotDeliveredWhenFeatureDisabled() throws Exception {
        // fetch-internal-users is OFF (default): internal emails must not be delivered, but a regular
        // direct email is unaffected.
        doReturn(false).when(emailConnectorConfig).isFetchInternalUsersEnabled(anyString());
        emailConnectorConfig.setEmailsInternalOnlyEnabled(false);
        setupMocks(200, "[]", 200, 0);

        RecipientSettings recipientSettings = new RecipientSettings(false, false, null, null,
            Set.of("regular-external@partner.com"),
            Set.of("rhuser1"), Set.of("internal@redhat.com"));
        EmailNotification emailNotification = new EmailNotification(
            "Not used",
            "123456",
            List.of(recipientSettings),
            new ArrayList<>(),
            new ArrayList<>(),
            false,
            null,
            buildInstantEmailContext(),
            false,
            "INSTANT"
        );
        JsonObject payload = JsonObject.mapFrom(emailNotification);

        String cloudEventId = sendCloudEventMessage(payload);
        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertTrue(data.getBoolean("successful"));

        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<String>> listCaptor = ArgumentCaptor.forClass((Class) List.class);
        verify(bopManager, times(1))
            .sendToBop(listCaptor.capture(), anyString(), anyString(), anyString());

        Set<String> receivedEmails = new HashSet<>();
        listCaptor.getAllValues().forEach(receivedEmails::addAll);
        // The internal email is dropped because the feature is off; the regular direct email remains.
        assertEquals(Set.of("regular-external@partner.com"), receivedEmails);
        assertEquals(1, data.getJsonObject("details").getInteger(TOTAL_RECIPIENTS_KEY));
    }

    @Test
    void testInternalEmailOnlyBlockIsNotForwardedToResolver() throws Exception {
        // A block that targets internal users by email only (no users, no group, no internal usernames)
        // must not be sent to the recipients resolver: there its empty users list would fall through the
        // "empty users = whole org" path and notify the entire org. The internal email itself is still
        // delivered directly by the connector.
        doReturn(true).when(emailConnectorConfig).isFetchInternalUsersEnabled(anyString());
        emailConnectorConfig.setEmailsInternalOnlyEnabled(false);
        setupMocks(200, "[]", 200, 0);

        RecipientSettings recipientSettings = new RecipientSettings(false, true, null, null,
            null, null, Set.of("internal@redhat.com"));
        EmailNotification emailNotification = new EmailNotification(
            "Not used",
            "123456",
            List.of(recipientSettings),
            new ArrayList<>(),
            new ArrayList<>(),
            false,
            null,
            buildInstantEmailContext(),
            false,
            "INSTANT"
        );
        JsonObject payload = JsonObject.mapFrom(emailNotification);

        String cloudEventId = sendCloudEventMessage(payload);
        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertTrue(data.getBoolean("successful"));

        // Regression guard: the internal-email-only block must not appear in any request sent to the
        // resolver. Before the fix the block was serialized (with its internal_emails) into the resolver
        // request, where its empty users list would make the resolver notify the whole org.
        MockServerLifecycleManager.getClient().verify(0,
            putRequestedFor(urlEqualTo("/internal/notifications/v1/recipients-resolver"))
                .withRequestBody(containing("internal@redhat.com")));

        // The internal email is still delivered directly by the connector.
        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<String>> listCaptor = ArgumentCaptor.forClass((Class) List.class);
        verify(bopManager, times(1))
            .sendToBop(listCaptor.capture(), anyString(), anyString(), anyString());

        Set<String> receivedEmails = new HashSet<>();
        listCaptor.getAllValues().forEach(receivedEmails::addAll);
        assertEquals(Set.of("internal@redhat.com"), receivedEmails);
        assertEquals(1, data.getJsonObject("details").getInteger(TOTAL_RECIPIENTS_KEY));
    }

    @Test
    void testLocalizedInstantEmailGroupsRecipientsByLocale() throws Exception {
        // Enable the localized-emails toggle for this notification's org.
        doReturn(true).when(emailConnectorConfig).isLocalizedEmailsEnabled(anyString());

        Set<User> users = new HashSet<>();
        users.add(TestUtils.createUserWithLocale("fr-user-1", "fr_FR"));
        users.add(TestUtils.createUserWithLocale("fr-user-2", "fr_FR"));
        users.add(TestUtils.createUserWithLocale("en-user-1", "en_US"));
        users.add(TestUtils.createUserWithLocale("no-locale-user", null));
        String strUsers = objectMapper.writeValueAsString(users);
        setupMocks(200, strUsers, 200, null);

        JsonObject payload = buildEmailPayload(buildInstantEmailContext(), false, null);
        String cloudEventId = sendCloudEventMessage(payload);

        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertTrue(data.getBoolean("successful"));
        assertEquals(4, data.getJsonObject("details").getInteger(TOTAL_RECIPIENTS_KEY));

        // One BOP send per distinct locale group: fr_FR (2 users), en_US (1 user) and the default
        // locale for the user without a locale (1 user) => 3 calls.
        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<String>> listCaptor = ArgumentCaptor.forClass((Class) List.class);
        verify(bopManager, times(3))
            .sendToBop(listCaptor.capture(), anyString(), anyString(), anyString());

        // The two French users must be sent together in a single batch.
        boolean frenchGroupSentTogether = listCaptor.getAllValues().stream()
            .anyMatch(batch -> new HashSet<>(batch).equals(Set.of("fr-user-1-email", "fr-user-2-email")));
        assertTrue(frenchGroupSentTogether, "French recipients should be grouped into a single BOP batch");

        Set<String> allRecipients = listCaptor.getAllValues().stream()
            .flatMap(List::stream)
            .collect(Collectors.toSet());
        assertEquals(
            Set.of("fr-user-1-email", "fr-user-2-email", "en-user-1-email", "no-locale-user-email"),
            allRecipients);

        assertMetricsIncrement(1, 0);
        assertHandlerDurationTimerRecorded(1);
    }

    @Test
    void testLocalizedInstantEmailDeduplicatesDirectAndResolvedEmails() throws Exception {
        // Enable the localized-emails toggle for this notification's org.
        doReturn(true).when(emailConnectorConfig).isLocalizedEmailsEnabled(anyString());

        // "fr-user-1" is resolved with a non-default locale and is ALSO provided as a direct email.
        Set<User> users = new HashSet<>();
        users.add(TestUtils.createUserWithLocale("fr-user-1", "fr_FR"));
        users.add(TestUtils.createUserWithLocale("en-user-1", "en_US"));
        String strUsers = objectMapper.writeValueAsString(users);
        setupMocks(200, strUsers, 200, null);

        // Direct emails: one overlaps the resolved French user, the other is unique.
        Set<String> directEmails = Set.of("fr-user-1-email", "direct-only@redhat.com");
        JsonObject payload = buildEmailPayload(buildInstantEmailContext(), false, directEmails);
        String cloudEventId = sendCloudEventMessage(payload);

        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertTrue(data.getBoolean("successful"));

        // The overlapping email must be counted once: fr-user-1, en-user-1 and direct-only => 3 recipients.
        assertEquals(3, data.getJsonObject("details").getInteger(TOTAL_RECIPIENTS_KEY));

        // One BOP send per distinct locale group: fr_FR, en_US and the default locale (direct-only) => 3 calls.
        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<String>> listCaptor = ArgumentCaptor.forClass((Class) List.class);
        verify(bopManager, times(3))
            .sendToBop(listCaptor.capture(), anyString(), anyString(), anyString());

        // The overlapping email must be sent exactly once despite appearing both as a resolved user and a direct email.
        long overlapOccurrences = listCaptor.getAllValues().stream()
            .flatMap(List::stream)
            .filter("fr-user-1-email"::equals)
            .count();
        assertEquals(1, overlapOccurrences,
            "An email present as both a resolved user and a direct email must be sent only once");

        // The resolved user's locale wins over the default-locale direct-email group: the overlapping email
        // is sent within the French batch, not alongside the direct-only recipient.
        boolean overlapSentWithFrenchGroup = listCaptor.getAllValues().stream()
            .anyMatch(batch -> new HashSet<>(batch).equals(Set.of("fr-user-1-email")));
        assertTrue(overlapSentWithFrenchGroup, "The overlapping email should be grouped with its resolved locale");

        Set<String> allRecipients = listCaptor.getAllValues().stream()
            .flatMap(List::stream)
            .collect(Collectors.toSet());
        assertEquals(
            Set.of("fr-user-1-email", "en-user-1-email", "direct-only@redhat.com"),
            allRecipients);

        assertMetricsIncrement(1, 0);
        assertHandlerDurationTimerRecorded(1);
    }

    @Test
    void testEmailsAreDeduplicatedCaseInsensitively() throws Exception {
        // Non-localized path (single BOP send). The same address is provided both as a resolved user's
        // email and as a direct email, in different cases. Email addresses are case-insensitive, so the
        // two must collapse into a single recipient instead of being sent the notification twice.
        User user = TestUtils.createUser("rh-user");
        user.setEmail("Mixed.Case@Redhat.com");
        String strUsers = objectMapper.writeValueAsString(Set.of(user));
        setupMocks(200, strUsers, 200, 0);

        JsonObject payload = buildEmailPayload(buildInstantEmailContext(), false, Set.of("mixed.case@redhat.com"));
        String cloudEventId = sendCloudEventMessage(payload);

        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertTrue(data.getBoolean("successful"));
        assertEquals(1, data.getJsonObject("details").getInteger(TOTAL_RECIPIENTS_KEY));

        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<String>> listCaptor = ArgumentCaptor.forClass((Class) List.class);
        verify(bopManager, times(1))
            .sendToBop(listCaptor.capture(), anyString(), anyString(), anyString());

        Set<String> receivedEmails = new HashSet<>();
        listCaptor.getAllValues().forEach(receivedEmails::addAll);
        // The two case-variants collapse to a single lower-cased address.
        assertEquals(Set.of("mixed.case@redhat.com"), receivedEmails);
    }

    @Test
    void testLocalizedInstantEmailRendersSubjectPerLocale() throws Exception {
        // Enable the localized-emails toggle for this notification's org.
        doReturn(true).when(emailConnectorConfig).isLocalizedEmailsEnabled(anyString());

        Set<User> users = new HashSet<>();
        users.add(TestUtils.createUserWithLocale("fr-user-1", "fr_FR"));
        users.add(TestUtils.createUserWithLocale("en-user-1", "en_US"));
        String strUsers = objectMapper.writeValueAsString(users);
        setupMocks(200, strUsers, 200, null);

        JsonObject payload = buildEmailPayload(buildInstantEmailContext(), false, null);
        String cloudEventId = sendCloudEventMessage(payload);

        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertTrue(data.getBoolean("successful"));

        // One BOP send per locale group (fr_FR and en_US). Capture the recipients together with the subject
        // rendered for that group so we can assert each group received its localized title.
        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<String>> recipientsCaptor = ArgumentCaptor.forClass((Class) List.class);
        final ArgumentCaptor<String> subjectCaptor = ArgumentCaptor.forClass(String.class);
        verify(bopManager, times(2))
            .sendToBop(recipientsCaptor.capture(), subjectCaptor.capture(), anyString(), anyString());

        String frenchSubject = null;
        String englishSubject = null;
        List<List<String>> recipientBatches = recipientsCaptor.getAllValues();
        List<String> subjects = subjectCaptor.getAllValues();
        for (int i = 0; i < recipientBatches.size(); i++) {
            if (recipientBatches.get(i).contains("fr-user-1-email")) {
                frenchSubject = subjects.get(i);
            } else if (recipientBatches.get(i).contains("en-user-1-email")) {
                englishSubject = subjects.get(i);
            }
        }

        // The instant email title falls back to the shared Common/insightsEmailTitle.txt template, whose
        // "Instant notification" prefix is localized via the layout message bundle. The severity prefix and
        // the display names are data, so they stay identical across locales.
        assertEquals("[MODERATE] Notification instantanée - New Advisory - Patch - Red Hat Enterprise Linux", frenchSubject,
            "French recipients must receive a French-localized subject");
        assertEquals("[MODERATE] Instant notification - New Advisory - Patch - Red Hat Enterprise Linux", englishSubject,
            "English recipients must receive an English subject");
    }

    @Test
    void testFailureFetchingRecipientsInternalError() {
        setupMocks(500, "", null, null);

        JsonObject payload = buildEmailPayload(buildInstantEmailContext(), false, null);
        String cloudEventId = sendCloudEventMessage(payload);

        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertFalse(data.getBoolean("successful"));
        assertEquals(0, data.getJsonObject("details").getInteger(TOTAL_RECIPIENTS_KEY));

        assertMetricsIncrement(0, 1);
        assertHandlerDurationTimerRecorded(1);
    }

    @Test
    void testFailureFetchingRecipientsTimeout() {
        setupMocks(200, "[]", null, 5000);

        JsonObject payload = buildEmailPayload(buildInstantEmailContext(), false, null);
        String cloudEventId = sendCloudEventMessage(payload);

        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertFalse(data.getBoolean("successful"));

        assertMetricsIncrement(0, 1);
        assertHandlerDurationTimerRecorded(1);
    }

    @Test
    void testFailureBopInternalError() throws Exception {
        Set<User> users = TestUtils.createUsers("user-1", "user-2", "user-3", "user-4", "user-5", "user-6", "user-7");
        String strUsers = objectMapper.writeValueAsString(users);
        setupMocks(200, strUsers, 500, null);

        JsonObject payload = buildEmailPayload(buildInstantEmailContext(), false, null);
        String cloudEventId = sendCloudEventMessage(payload);

        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertFalse(data.getBoolean("successful"));

        assertMetricsIncrement(0, 1);
        assertHandlerDurationTimerRecorded(1);
    }

    @Test
    void testFailureBopTimeout() throws Exception {
        Set<User> users = TestUtils.createUsers("user-1", "user-2", "user-3", "user-4", "user-5", "user-6", "user-7");
        String strUsers = objectMapper.writeValueAsString(users);

        MockServerLifecycleManager.getClient().resetAll();
        MockServerLifecycleManager.getClient().stubFor(
            put(urlEqualTo("/internal/notifications/v1/recipients-resolver"))
                .willReturn(aResponse()
                    .withStatus(200)
                    .withHeader("Content-Type", "application/json")
                    .withBody(strUsers))
        );
        MockServerLifecycleManager.getClient().stubFor(
            post(urlEqualTo("/v1/sendEmails"))
                .willReturn(aResponse()
                    .withStatus(200)
                    .withHeader("Content-Type", "application/json")
                    .withFixedDelay(5000))
        );

        JsonObject payload = buildEmailPayload(buildInstantEmailContext(), false, null);
        String cloudEventId = sendCloudEventMessage(payload);

        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertFalse(data.getBoolean("successful"));

        assertMetricsIncrement(0, 1);
        assertHandlerDurationTimerRecorded(1);
    }

    // --- Helper methods ---

    private JsonObject buildEmailPayload(Map<String, Object> eventData, boolean isDailyDigest, Set<String> emailRecipients) {
        RecipientSettings recipientSettings = new RecipientSettings(false, false, null, null, emailRecipients);

        EmailNotification emailNotification = new EmailNotification(
            "Not used",
            "123456",
            List.of(recipientSettings),
            new ArrayList<>(),
            new ArrayList<>(),
            false,
            null,
            eventData,
            isDailyDigest,
            isDailyDigest ? "DAILY" : "INSTANT"
        );

        return JsonObject.mapFrom(emailNotification);
    }

    private static void checkRecipientsAndHistory(int usersAndRecipientsTotalNumber, List<List<String>> recipientsSentToBop,
                                                  JsonObject data, boolean emailsInternalOnlyEnabled, String filteredRecipient) {
        Set<String> receivedEmails = new HashSet<>();
        for (List<String> recipientsList : recipientsSentToBop) {
            assertTrue(recipientsList.size() <= 3);
            receivedEmails.addAll(recipientsList);
        }

        if (emailsInternalOnlyEnabled) {
            assertFalse(receivedEmails.contains(filteredRecipient));
            assertEquals(usersAndRecipientsTotalNumber - 1, receivedEmails.size());
        } else {
            assertTrue(receivedEmails.contains(filteredRecipient));
            assertEquals(usersAndRecipientsTotalNumber, receivedEmails.size());
        }

        assertTrue(data.getBoolean("successful"));

        if (emailsInternalOnlyEnabled) {
            assertEquals(usersAndRecipientsTotalNumber - 1, data.getJsonObject("details").getInteger(TOTAL_RECIPIENTS_KEY));
        } else {
            assertEquals(usersAndRecipientsTotalNumber, data.getJsonObject("details").getInteger(TOTAL_RECIPIENTS_KEY));
        }
    }

    @Test
    void testEmailSentMetricForInstantNotification() throws Exception {
        Set<User> users = TestUtils.createUsers("user-1");
        String strUsers = objectMapper.writeValueAsString(users);
        setupMocks(200, strUsers, 200, 0);

        micrometerAssertionHelper.saveCounterValueWithTagsBeforeTest(
            SENT_COUNTER_NAME,
            TAG_CONNECTOR, "email_subscription",
            TAG_BUNDLE, "rhel",
            TAG_APPLICATION, "patch",
            TAG_EVENT_TYPE, "new-advisory"
        );
        micrometerAssertionHelper.saveTimerCountWithTagsBeforeTest(
            INTEGRATION_TIME_TIMER_NAME,
            TAG_CONNECTOR, "email_subscription",
            TAG_BUNDLE, "rhel",
            TAG_APPLICATION, "patch",
            TAG_EVENT_TYPE, "new-advisory"
        );

        JsonObject payload = buildEmailPayload(buildInstantEmailContext(), false, null);
        String cloudEventId = sendCloudEventMessage(payload);

        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertTrue(data.getBoolean("successful"));

        micrometerAssertionHelper.awaitAndAssertCounterIncrementWithTags(
            SENT_COUNTER_NAME, 1.0,
            TAG_CONNECTOR, "email_subscription",
            TAG_BUNDLE, "rhel",
            TAG_APPLICATION, "patch",
            TAG_EVENT_TYPE, "new-advisory"
        );
        micrometerAssertionHelper.awaitAndAssertTimerCountIncrementWithTags(
            INTEGRATION_TIME_TIMER_NAME, 1L,
            TAG_CONNECTOR, "email_subscription",
            TAG_BUNDLE, "rhel",
            TAG_APPLICATION, "patch",
            TAG_EVENT_TYPE, "new-advisory"
        );
    }

    @Test
    void testEmailSentMetricForDailyDigest() throws Exception {
        Set<User> users = TestUtils.createUsers("user-1");
        String strUsers = objectMapper.writeValueAsString(users);
        setupMocks(200, strUsers, 200, 0);

        micrometerAssertionHelper.saveCounterValueWithTagsBeforeTest(
            SENT_COUNTER_NAME,
            TAG_CONNECTOR, "email_subscription",
            TAG_BUNDLE, "unknown",
            TAG_APPLICATION, "unknown",
            TAG_EVENT_TYPE, "unknown"
        );
        micrometerAssertionHelper.saveTimerCountWithTagsBeforeTest(
            INTEGRATION_TIME_TIMER_NAME,
            TAG_CONNECTOR, "email_subscription",
            TAG_BUNDLE, "unknown",
            TAG_APPLICATION, "unknown",
            TAG_EVENT_TYPE, "unknown"
        );

        JsonObject payload = buildEmailPayload(buildRhelDailyDigestEmailContext(), true, null);
        String cloudEventId = sendCloudEventMessage(payload);

        JsonObject data = waitForOutgoingMessage(cloudEventId);
        assertTrue(data.getBoolean("successful"));

        // Daily digest emails don't carry bundle/application/event_type in the CloudEvent data,
        // so those tags default to "unknown".
        micrometerAssertionHelper.awaitAndAssertCounterIncrementWithTags(
            SENT_COUNTER_NAME, 1.0,
            TAG_CONNECTOR, "email_subscription",
            TAG_BUNDLE, "unknown",
            TAG_APPLICATION, "unknown",
            TAG_EVENT_TYPE, "unknown"
        );
        micrometerAssertionHelper.awaitAndAssertTimerCountIncrementWithTags(
            INTEGRATION_TIME_TIMER_NAME, 1L,
            TAG_CONNECTOR, "email_subscription",
            TAG_BUNDLE, "unknown",
            TAG_APPLICATION, "unknown",
            TAG_EVENT_TYPE, "unknown"
        );
    }

    private Map<String, Object> buildInstantEmailContext() {
        TypeReference<HashMap<String, Object>> typeRef = new TypeReference<>() { };
        try {
            return objectMapper.readValue(PATCH_TEST_EVENT, typeRef);
        } catch (JsonProcessingException e) {
            fail(e);
            return null;
        }
    }

    private Map<String, Object> buildRhelDailyDigestEmailContext() {
        TypeReference<HashMap<String, Object>> typeRef = new TypeReference<>() { };

        List<ApplicationAggregatedData> applicationAggregatedDataList = new ArrayList<>();
        try {
            applicationAggregatedDataList.add(new ApplicationAggregatedData(
                "advisor",
                objectMapper.readValue(JSON_ADVISOR_DEFAULT_AGGREGATION_CONTEXT, typeRef)
            ));
            applicationAggregatedDataList.add(new ApplicationAggregatedData(
                "compliance",
                templateService.convertActionToContextMap(TestHelpers.createComplianceAction())
            ));
            applicationAggregatedDataList.add(new ApplicationAggregatedData(
                "inventory",
                objectMapper.readValue(JSON_INVENTORY_DEFAULT_AGGREGATION_CONTEXT, typeRef)
            ));
            applicationAggregatedDataList.add(new ApplicationAggregatedData(
                "patch",
                objectMapper.readValue(JSON_PATCH_DEFAULT_AGGREGATION_CONTEXT, typeRef)
            ));
            applicationAggregatedDataList.add(new ApplicationAggregatedData(
                "resource-optimization",
                objectMapper.readValue(JSON_RESOURCE_OPTIMIZATION_DEFAULT_AGGREGATION_CONTEXT, typeRef)
            ));
            applicationAggregatedDataList.add(new ApplicationAggregatedData(
                "vulnerability",
                templateService.convertActionToContextMap(TestHelpers.createVulnerabilityAction())
            ));
        } catch (JsonProcessingException e) {
            fail(e);
        }

        Map<String, Object> additionalContext = new HashMap<>();
        additionalContext.put("environment", Map.of("url", "https://root.env.url.com"));
        additionalContext.put("bundle_name", "rhel");
        additionalContext.put("bundle_display_name", "Red Hat Enterprise Linux");
        additionalContext.put("pendo_type", null);
        additionalContext.put("application_aggregated_data_list", new JsonArray(objectMapper.convertValue(applicationAggregatedDataList, List.class)));

        return additionalContext;
    }
}
