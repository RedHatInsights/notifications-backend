package com.redhat.cloud.notifications.processors.email;

import com.redhat.cloud.notifications.config.EngineConfig;
import com.redhat.cloud.notifications.db.repositories.EndpointRepository;
import com.redhat.cloud.notifications.db.repositories.SubscriptionRepository;
import com.redhat.cloud.notifications.events.EventWrapper;
import com.redhat.cloud.notifications.events.EventWrapperAction;
import com.redhat.cloud.notifications.ingress.Action;
import com.redhat.cloud.notifications.ingress.InternalUsers;
import com.redhat.cloud.notifications.ingress.Recipient;
import com.redhat.cloud.notifications.models.Application;
import com.redhat.cloud.notifications.models.Bundle;
import com.redhat.cloud.notifications.models.Endpoint;
import com.redhat.cloud.notifications.models.Event;
import com.redhat.cloud.notifications.models.EventType;
import com.redhat.cloud.notifications.models.EventTypeKeyBundleAppEventTriplet;
import com.redhat.cloud.notifications.models.SubscriptionType;
import com.redhat.cloud.notifications.models.SystemSubscriptionProperties;
import com.redhat.cloud.notifications.processors.ConnectorSender;
import com.redhat.cloud.notifications.processors.email.connector.dto.RecipientSettings;
import com.redhat.cloud.notifications.qute.templates.TemplateService;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.redhat.cloud.notifications.TestHelpers.createPoliciesAction;
import static java.util.stream.Collectors.toSet;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;

@QuarkusTest
public class EmailProcessorTest {
    @InjectMock
    ConnectorSender connectorSender;

    @InjectMock
    EmailActorsResolver emailActorsResolver;

    @Inject
    EmailProcessor emailProcessor;

    @InjectMock
    SubscriptionRepository subscriptionRepository;

    @InjectMock
    EndpointRepository endpointRepository;

    @InjectSpy
    TemplateService quteTemplateService;

    @InjectSpy
    EngineConfig engineConfig;

    /**
     * Creates a stub event with just the necessary elements to satisfy what is
     * required in the tests of this class.
     */
    private Event setUpStubEvent() {
        final List<String> users = List.of("foo", "bar", "baz");
        final List<String> emails = List.of("john@doe.com", "jane@doe.com");

        final Recipient recipients = new Recipient();
        recipients.setIgnoreUserPreferences(true);
        recipients.setOnlyAdmins(true);
        recipients.setUsers(users);
        recipients.setEmails(emails);

        Action action = createPoliciesAction(RandomStringUtils.secure().nextNumeric(6), "rhel", "policies", RandomStringUtils.secure().nextAlphanumeric(10));
        action.setRecipients(List.of(recipients));

        final EventWrapper<Action, EventTypeKeyBundleAppEventTriplet> eventWrapper = new EventWrapperAction(action);

        final Bundle bundle = new Bundle();
        bundle.setName("email-processor-test-bundle-name");
        final Application application = new Application();
        application.setBundle(bundle);
        application.setName("email-processor-test-application-name");

        final EventType eventType = new EventType();
        eventType.setApplication(application);
        eventType.setName("email-processor-test-event-type");

        final Event event = new Event();
        event.setId(UUID.randomUUID());
        event.setEventWrapper(eventWrapper);
        event.setEventType(eventType);
        event.setBundleDisplayName("Red Hat Enterprise Linux");
        event.setApplicationDisplayName("Advisor");
        event.setEventTypeDisplayName("Test event type");
        event.setOrgId("email-processor-test-event-type-org-id");

        return event;
    }

    /**
     * Creates three very specific stub endpoints. The goal of having these
     * very specific endpoints created is to satisfy what is required in the
     * {@link EmailProcessorTest#testExtractAndTransformRecipientSettings()}
     * test.
     * @return <ul>
     * <li>A first endpoint with the "ignore user preferences" flag set to
     * true, and the "admin only" flag set to false, and with a group UUID set.
     * </li>
     * <li>A second endpoint with both the "ignore user preferences" and "admin
     * only" flags set to true, and with a group UUID set.</li>
     * <li>A third endpoint without a group UUID set, and both "ignore user
     * preferences" and "admin only" flags set to false./li>
     * </ul>
     */
    private List<Endpoint> setUpStubEndpoints() {
        // Create the first properties and the first endpoint.
        final SystemSubscriptionProperties systemSubscriptionProperties = new SystemSubscriptionProperties();
        final UUID groupId1 = UUID.randomUUID();
        systemSubscriptionProperties.setGroupId(groupId1);
        systemSubscriptionProperties.setGroupIds(Set.of(groupId1));
        systemSubscriptionProperties.setIgnorePreferences(true);
        systemSubscriptionProperties.setOnlyAdmins(false);

        final Endpoint endpoint = new Endpoint();
        endpoint.setProperties(systemSubscriptionProperties);

        // Create the second properties and the second endpoint.
        final SystemSubscriptionProperties systemSubscriptionProperties2 = new SystemSubscriptionProperties();
        final UUID groupId2 = UUID.randomUUID();
        systemSubscriptionProperties2.setGroupId(groupId2);
        systemSubscriptionProperties2.setGroupIds(Set.of(groupId2));
        systemSubscriptionProperties2.setIgnorePreferences(true);
        systemSubscriptionProperties2.setOnlyAdmins(true);

        final Endpoint endpoint2 = new Endpoint();
        endpoint2.setProperties(systemSubscriptionProperties2);

        // Create the third properties and the third endpoint.
        final SystemSubscriptionProperties systemSubscriptionProperties3 = new SystemSubscriptionProperties();
        systemSubscriptionProperties3.setIgnorePreferences(false);
        systemSubscriptionProperties3.setOnlyAdmins(false);

        final Endpoint endpoint3 = new Endpoint();
        endpoint3.setProperties(systemSubscriptionProperties3);

        return List.of(endpoint, endpoint2, endpoint3);
    }

    /**
     * Tests that the function under test is able to extract the recipient
     * settings from the stubbed event and endpoints' list.
     */
    @Test
    void testExtractAndTransformRecipientSettings() {
        final Event event = setUpStubEvent();
        final List<Endpoint> endpoints = setUpStubEndpoints();

        // Call the function under test.
        final Set<RecipientSettings> resultSet = emailProcessor.extractAndTransformRecipientSettings(event, endpoints);

        // Assert that the generated recipient settings contain the right
        // values.
        for (final RecipientSettings recipientSettings : resultSet) {
            // When the users are empty we know that the recipient settings
            // were generated from the endpoints. Otherwise, they were
            // generated from the event.
            if (recipientSettings.getUsers().isEmpty()) {
                // When the group ID is null, we know we have the third
                // endpoint in our hands, which should have both flags set to
                // false.
                if (recipientSettings.getGroupUUID() == null) {
                    Assertions.assertFalse(recipientSettings.isAdminsOnly(), String.format("the created recipient settings should have the \"admins only\" flag set to false: %s", recipientSettings));
                    Assertions.assertFalse(recipientSettings.isIgnoreUserPreferences(), String.format("the created recipient settings should have the \"ignore user preferences\" flag set to false: %s", recipientSettings));
                } else {
                    // In this case we need to find which endpoint the
                    // recipient settings correspond to, in order to compare
                    // the flags properly.
                    final Optional<Endpoint> endpoint = endpoints.stream()
                        .filter(e -> recipientSettings.getGroupUUID().equals(e.getProperties(SystemSubscriptionProperties.class).getGroupId()))
                        .findAny();

                    if (endpoint.isEmpty()) {
                        Assertions.fail("unable to find the endpoint with the specified group");
                    }

                    final SystemSubscriptionProperties properties = endpoint.get().getProperties(SystemSubscriptionProperties.class);

                    Assertions.assertFalse(recipientSettings.isIgnoreUserPreferences(), "the \"ignore user preferences\" flag must always be false in endpoint recipient settings");
                    Assertions.assertEquals(properties.isOnlyAdmins(), recipientSettings.isAdminsOnly(), "the \"admins only\" flag in the recipient settings does not match the same flag in the endpoint's properties");
                }
            } else {
                Assertions.assertTrue(recipientSettings.isAdminsOnly(), "the \"admins only\" flag in the recipient settings does not match the same flag from the event");
                Assertions.assertTrue(recipientSettings.isIgnoreUserPreferences(), "the \"ignore user preferences\" flag in the recipient settings does not match the same flag from the event");
            }
        }
    }

    /**
     * Tests that when there is no associated email template for the given
     * event, then the processor ignores the event.
     */
    @Test
    void testMissingEmailTemplate() {
        // Prepare the required stubs.
        final Event event = setUpStubEvent();
        final List<Endpoint> endpoints = setUpStubEndpoints();

        // Call the processor under test.
        emailProcessor.process(event, endpoints);

        // Verify that the processor returned without calling any further
        // dependencies in the code.
        Mockito.verify(endpointRepository, Mockito.times(0)).getTargetEmailEndpointsForAggregation(anyString(), anySet());
        Mockito.verify(connectorSender, Mockito.times(0)).send(any(Event.class), any(Endpoint.class), any(JsonObject.class));
    }

    /**
     * Tests that when the subscribers list to the event is empty, and the
     * extracted recipient settings from both the event and the endpoints do
     * not contain a single "ignore user preferences" flag set to true, then
     * the processor ignores the event.
     */
    @Test
    void testIgnoreUserPreferencesEmptySubscribers() {
        // Prepare the required stubs.
        final Event event = setUpStubEvent();

        // Set the "ignore user preferences" to false, so that one of the
        // conditions to remove the resulting recipient settings from the set
        // in the email processor is met.
        final EventWrapper<Action, EventTypeKeyBundleAppEventTriplet> eventWrapper = (EventWrapper<Action, EventTypeKeyBundleAppEventTriplet>) event.getEventWrapper();
        final List<Recipient> recipientsMaybe = eventWrapper.getEvent().getRecipients();
        if (recipientsMaybe.isEmpty()) {
            Assertions.fail("the \"recipients\" object from the stubbed event is empty");
        }
        final Recipient recipients = recipientsMaybe.get(0);
        recipients.setIgnoreUserPreferences(false);

        final List<Endpoint> endpoints = setUpStubEndpoints();

        // Set all the user preferences' "ignore user preferences" flag to
        // false, so that one of the conditions to remove the resulting
        // recipient settings from the set in the email processor is met.
        for (final Endpoint endpoint : endpoints) {
            final SystemSubscriptionProperties properties = endpoint.getProperties(SystemSubscriptionProperties.class);
            properties.setIgnorePreferences(false);
        }

                // Do not return any subscribers for this test, so that the other
        // condition to remove the resulting recipient settings from the set
        // in the email processor is met.
        Mockito.when(subscriptionRepository.getSubscribers(event.getOrgId(), event.getEventType().getId(), SubscriptionType.INSTANT, Optional.empty())).thenReturn(List.of());

        // Call the processor under test.
        emailProcessor.process(event, endpoints);

        // Verify that the processor returned without calling any further
        // dependencies in the code.
        Mockito.verify(endpointRepository, Mockito.times(0)).getTargetEmailEndpointsForAggregation(anyString(), anySet());
        Mockito.verify(connectorSender, Mockito.times(0)).send(any(Event.class), any(Endpoint.class), any(JsonObject.class));
    }

    /**
     * Tests that when everything goes right, then the connector receives the
     * correct payload.
     */
    @Test
    void testSuccess() {
        Mockito.when(engineConfig.isDefaultTemplateEnabled()).thenReturn(true);
        Mockito.when(quteTemplateService.isDefaultEmailTemplateEnabled()).thenReturn(true);
        quteTemplateService.init();

        // Prepare the required stubs.
        final Event event = setUpStubEvent();
        final List<Endpoint> endpoints = setUpStubEndpoints();

        // Mock a list of subscribers that simulate the ones that should be
        // notified for the event.
        final List<String> subscribers = List.of("subscriber-a", "subscriber-b", "subscriber-c");
        Mockito.when(subscriptionRepository.getSubscribers(event.getOrgId(), event.getEventType().getId(), SubscriptionType.INSTANT, Optional.empty())).thenReturn(subscribers);

        // Mock the sender and the default recipients of the email
        final String stubbedSender = "Red Hat Insights noreply@redhat.com";
        Mockito.when(emailActorsResolver.getEmailSender(any())).thenReturn(stubbedSender);

        // Call the processor under test.
        emailProcessor.process(event, endpoints);

        // Verify that the connector was called with the right parameters.
        final ArgumentCaptor<Event> capturedEvent = ArgumentCaptor.forClass(Event.class);
        final ArgumentCaptor<Endpoint> capturedEndpoint = ArgumentCaptor.forClass(Endpoint.class);
        final ArgumentCaptor<JsonObject> capturedPayload = ArgumentCaptor.forClass(JsonObject.class);
        Mockito.verify(connectorSender, Mockito.times(1)).send(capturedEvent.capture(), capturedEndpoint.capture(), capturedPayload.capture());

        Assertions.assertEquals(event, capturedEvent.getValue(), "the captured event does not match with the stubbed one");
        Assertions.assertEquals(endpoints.getFirst(), capturedEndpoint.getValue(), "the captured endpoint does not match with the stubbed one");

        final JsonObject payload = capturedPayload.getValue();
        final String resultOrgId = payload.getString("org_id");
        final String resultEmailSender = payload.getString("email_sender");
        final Set<String> resultSubscribers = payload.getJsonArray("subscribers").stream().map(String.class::cast).collect(toSet());
        final Set<RecipientSettings> resultRecipientSettings = payload.getJsonArray("recipient_settings")
            .stream()
            .map(JsonObject.class::cast)
            .map(jsonRs -> {
                final String groupUUID = jsonRs.getString("group_uuid");

                final RecipientSettings rs = new RecipientSettings(
                    jsonRs.getBoolean("admins_only"),
                    jsonRs.getBoolean("ignore_user_preferences"),
                    (groupUUID == null) ? null : UUID.fromString(groupUUID),
                    jsonRs.getJsonArray("users").stream().map(String.class::cast).collect(toSet()),
                    jsonRs.getJsonArray("emails").stream().map(String.class::cast).collect(toSet()),
                    jsonRs.getJsonArray("internal_usernames").stream().map(String.class::cast).collect(toSet()),
                    jsonRs.getJsonArray("internal_emails").stream().map(String.class::cast).collect(toSet())
                );
                if (jsonRs.getJsonArray("group_ids") != null) {
                    rs.setGroupIds(jsonRs.getJsonArray("group_ids").stream().map(String.class::cast).map(UUID::fromString).collect(toSet()));
                }
                return rs;
            }).collect(toSet());

        Assertions.assertTrue(resultRecipientSettings.stream().anyMatch(RecipientSettings::isIgnoreUserPreferences), "at least one recipient setting should ignore user preferences");
        Assertions.assertEquals("MODERATE", payload.getJsonObject("event_data").getString("severity"), "the severity does not match with expectation ");
        Assertions.assertEquals(stubbedSender, resultEmailSender, "the rendered email's sender from the email notification does not match the stubbed sender");
        Assertions.assertEquals(event.getOrgId(), resultOrgId, "the organization ID from the email notification does not match the one set in the stubbed event");
        Assertions.assertEquals(Set.copyOf(subscribers), resultSubscribers, "the subscribers set in the email notification do not match the stubbed ones");

        final Set<RecipientSettings> recipientSettings = emailProcessor.extractAndTransformRecipientSettings(event, endpoints);
        Assertions.assertIterableEquals(recipientSettings, resultRecipientSettings, "the recipient settings set in the email notification do not match the stubbed ones");
    }

    /**
     * Mirror of {@link #testIgnoreUserPreferencesEmptySubscribers()} for internal users: a block that
     * targets internal users (Red Hat employees) must survive the "no subscribers + preferences not
     * ignored" gate, because internal users are not org members and have no subscriptions. The connector
     * must therefore still be called even when there are no subscribers and user preferences are honored.
     */
    @Test
    void testInternalRecipientsSurviveEmptySubscribersGate() {
        Mockito.when(engineConfig.isDefaultTemplateEnabled()).thenReturn(true);
        Mockito.when(quteTemplateService.isDefaultEmailTemplateEnabled()).thenReturn(true);
        quteTemplateService.init();

        final Event event = setUpStubEvent();

        // The event targets internal users but does NOT ignore user preferences, and targets no org users.
        final EventWrapper<Action, EventTypeKeyBundleAppEventTriplet> eventWrapper = (EventWrapper<Action, EventTypeKeyBundleAppEventTriplet>) event.getEventWrapper();
        final Recipient recipients = eventWrapper.getEvent().getRecipients().get(0);
        recipients.setIgnoreUserPreferences(false);
        recipients.setUsers(List.of());
        recipients.setEmails(List.of());
        final InternalUsers internalUsers = new InternalUsers();
        internalUsers.setUsernames(List.of("rh-employee"));
        recipients.setInternalUsers(internalUsers);

        final List<Endpoint> endpoints = setUpStubEndpoints();
        for (final Endpoint endpoint : endpoints) {
            endpoint.getProperties(SystemSubscriptionProperties.class).setIgnorePreferences(false);
        }

        // No subscribers: without the internal-users carve-out, every recipient block would be dropped.
        Mockito.when(subscriptionRepository.getSubscribers(event.getOrgId(), event.getEventType().getId(), SubscriptionType.INSTANT, Optional.empty())).thenReturn(List.of());

        final String stubbedSender = "Red Hat Insights noreply@redhat.com";
        Mockito.when(emailActorsResolver.getEmailSender(any())).thenReturn(stubbedSender);

        // Call the processor under test.
        emailProcessor.process(event, endpoints);

        // The internal-bearing block survives the gate, so the connector is still called.
        final ArgumentCaptor<JsonObject> capturedPayload = ArgumentCaptor.forClass(JsonObject.class);
        Mockito.verify(connectorSender, Mockito.times(1)).send(any(Event.class), any(Endpoint.class), capturedPayload.capture());

        final boolean hasInternalBlock = capturedPayload.getValue().getJsonArray("recipient_settings").stream()
            .map(JsonObject.class::cast)
            .anyMatch(rs -> rs.getJsonArray("internal_usernames") != null && !rs.getJsonArray("internal_usernames").isEmpty());
        Assertions.assertTrue(hasInternalBlock, "the internal-bearing recipient block must be forwarded to the connector");
    }

    @Test
    void testInstantEmailIncludesSubscriptionType() {
        Mockito.when(engineConfig.isDefaultTemplateEnabled()).thenReturn(true);
        Mockito.when(quteTemplateService.isDefaultEmailTemplateEnabled()).thenReturn(true);
        quteTemplateService.init();

        final Event event = setUpStubEvent();
        final List<Endpoint> endpoints = setUpStubEndpoints();

        final List<String> subscribers = List.of("subscriber-a");
        Mockito.when(subscriptionRepository.getSubscribers(event.getOrgId(), event.getEventType().getId(), SubscriptionType.INSTANT, Optional.empty())).thenReturn(subscribers);

        final String stubbedSender = "Red Hat Insights noreply@redhat.com";
        Mockito.when(emailActorsResolver.getEmailSender(any())).thenReturn(stubbedSender);

        emailProcessor.process(event, endpoints);

        final ArgumentCaptor<JsonObject> capturedPayload = ArgumentCaptor.forClass(JsonObject.class);
        Mockito.verify(connectorSender, Mockito.times(1)).send(any(Event.class), any(Endpoint.class), capturedPayload.capture());

        final JsonObject payload = capturedPayload.getValue();
        Assertions.assertEquals("INSTANT", payload.getString("subscription_type"), "subscription type should be INSTANT for instant emails");
        Assertions.assertFalse(payload.getBoolean("id_daily_digest"), "instant emails should not be marked as daily digest");
    }
}
