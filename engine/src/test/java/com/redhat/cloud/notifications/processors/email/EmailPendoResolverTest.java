package com.redhat.cloud.notifications.processors.email;

import com.redhat.cloud.notifications.config.EngineConfig;
import com.redhat.cloud.notifications.models.Application;
import com.redhat.cloud.notifications.models.Bundle;
import com.redhat.cloud.notifications.models.Event;
import com.redhat.cloud.notifications.models.EventType;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

@QuarkusTest
class EmailPendoResolverTest {

    @Inject
    EmailPendoResolver emailPendoResolver;

    @InjectSpy
    EngineConfig engineConfig;

    /**
     * Tests the default (general) pendo message type.
     */
    @Test
    void testDefaultEmailPendoMessage() {
        Event event = buildEvent(null, "rhel", "policies");
        assertEquals(PendoMessageType.GENERAL, emailPendoResolver.getPendoMessageType(event, false, false), "unexpected pendo message type returned from the function under test");
        assertNull(emailPendoResolver.getPendoMessageType(event, true, false), "general pendo message type should not be generated in case of forced email (ignoreUserPreferences)");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testDefaultEmailPendoMessageOutage(boolean ignoreUserPreferences) {
        Event event = buildEvent(null, "rhel", "policies");
        // The outage (incident) message is always returned regardless of the forced email flag.
        assertEquals(PendoMessageType.OUTAGE, emailPendoResolver.getPendoMessageType(event, ignoreUserPreferences, true), "unexpected pendo message type returned from the function under test");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testDefaultEmailPendoMessageOnEmailOnlyEnv(boolean ignoreUserPreferences) {
        when(engineConfig.isEmailsOnlyModeEnabled()).thenReturn(true);

        Event event = buildEvent(null, "rhel", "policies");
        assertNull(emailPendoResolver.getPendoMessageType(event, ignoreUserPreferences, false), "no general pendo message type should be generated in emails-only mode");
        // The outage message is not suppressed by the emails-only mode.
        assertEquals(PendoMessageType.OUTAGE, emailPendoResolver.getPendoMessageType(event, ignoreUserPreferences, true), "outage pendo message type should still be generated in emails-only mode");
    }

    /**
     * Tests that no general pendo message is shown for OCM events.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testOpenshiftClusterManagerPendoMessage(boolean ignoreUserPreferences) {
        Event event = buildEvent("prod", "openshift", "cluster-manager");
        assertNull(emailPendoResolver.getPendoMessageType(event, ignoreUserPreferences, false), "no general pendo message type should be generated for OCM events");

        event = buildEvent("stage", "openshift", "cluster-manager");
        assertNull(emailPendoResolver.getPendoMessageType(event, ignoreUserPreferences, false), "no general pendo message type should be generated for OCM events");
    }

    /**
     * Tests that no general pendo message is shown for Lightwell events.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testLightwellPendoMessage(boolean ignoreUserPreferences) {
        Event event = buildEvent(null, "lightwell", "lightwell");
        assertNull(emailPendoResolver.getPendoMessageType(event, ignoreUserPreferences, false), "no general pendo message type should be generated for Lightwell events");
    }

    private static Event buildEvent(String sourceEnvironment, String bundleName, String appName) {

        Bundle bundle = new Bundle();
        bundle.setName(bundleName);

        Application app = new Application();
        app.setBundle(bundle);
        app.setName(appName);

        EventType eventType = new EventType();
        eventType.setApplication(app);

        Event event = new Event();
        event.setOrgId("12345");
        event.setEventType(eventType);
        event.setSourceEnvironment(sourceEnvironment);

        return event;
    }
}
