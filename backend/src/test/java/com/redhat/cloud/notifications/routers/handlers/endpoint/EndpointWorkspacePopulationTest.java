package com.redhat.cloud.notifications.routers.handlers.endpoint;

import com.redhat.cloud.notifications.MockServerConfig;
import com.redhat.cloud.notifications.TestConstants;
import com.redhat.cloud.notifications.TestHelpers;
import com.redhat.cloud.notifications.TestLifecycleManager;
import com.redhat.cloud.notifications.auth.kessel.KesselTestHelper;
import com.redhat.cloud.notifications.db.DbIsolatedTest;
import com.redhat.cloud.notifications.db.repositories.EndpointRepository;
import com.redhat.cloud.notifications.db.repositories.WorkspaceRepository;
import com.redhat.cloud.notifications.models.Endpoint;
import com.redhat.cloud.notifications.models.EndpointType;
import com.redhat.cloud.notifications.models.SystemSubscriptionProperties;
import com.redhat.cloud.notifications.models.WebhookProperties;
import com.redhat.cloud.notifications.models.dto.v1.endpoint.EndpointMapper;
import com.redhat.cloud.notifications.routers.models.RequestSystemSubscriptionProperties;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import io.restassured.http.Header;
import io.restassured.response.Response;
import io.vertx.core.json.Json;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.apache.http.HttpStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.redhat.cloud.notifications.MockServerConfig.RbacAccess.FULL_ACCESS;
import static com.redhat.cloud.notifications.TestConstants.DEFAULT_ACCOUNT_ID;
import static com.redhat.cloud.notifications.TestConstants.DEFAULT_ORG_ID;
import static com.redhat.cloud.notifications.TestConstants.DEFAULT_USER;
import static com.redhat.cloud.notifications.models.EndpointType.WEBHOOK;
import static com.redhat.cloud.notifications.models.HttpType.POST;
import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * RHCLOUD-53876: integration tests covering the automatic workspace
 * assignment on integration creation. Endpoints created for an organization
 * must be assigned to the org's default workspace, and system endpoints
 * (no org ID) must be assigned the system workspace.
 *
 * The RBAC workspace lookup is disabled in the test profile, so the expected
 * workspace IDs are the deterministic UUIDs derived from the org IDs.
 */
@QuarkusTest
@QuarkusTestResource(TestLifecycleManager.class)
public class EndpointWorkspacePopulationTest extends DbIsolatedTest {

    @Inject
    EntityManager entityManager;

    @Inject
    EndpointRepository endpointRepository;

    @Inject
    WorkspaceRepository workspaceRepository;

    @Inject
    EndpointMapper endpointMapper;

    @BeforeEach
    void beforeEach() {
        RestAssured.basePath = TestConstants.API_INTEGRATIONS_V_1_0;
    }

    /**
     * Creating an integration from the public REST API must assign it to the
     * org's default workspace, and the underlying "workspace" row must exist
     * with the org ID set. Two endpoints from the same org must share the same
     * workspace.
     */
    @Test
    void testEndpointCreationFromPublicApiAssignsWorkspace() {
        Header identityHeader = mockIdentity();

        createWebhookEndpointViaApi(identityHeader, "workspace-population-webhook-1");
        createWebhookEndpointViaApi(identityHeader, "workspace-population-webhook-2");

        UUID expectedWorkspaceId = KesselTestHelper.getDeterministicWorkspaceId(DEFAULT_ORG_ID);
        assertEndpointHasWorkspace("workspace-population-webhook-1", expectedWorkspaceId);
        assertEndpointHasWorkspace("workspace-population-webhook-2", expectedWorkspaceId);
    }

    /**
     * The internal "system subscription" endpoints (email and drawer) are
     * org-scoped even though they are created by an internal flow, so they
     * must also be assigned to the org's default workspace.
     */
    @Test
    void testSystemSubscriptionCreationAssignsWorkspace() {
        Header identityHeader = mockIdentity();

        RequestSystemSubscriptionProperties requestProps = new RequestSystemSubscriptionProperties();

        Response response = given()
            .header(identityHeader)
            .when()
            .contentType(JSON)
            .body(Json.encode(requestProps))
            .post("/endpoints/system/email_subscription")
            .then()
            .statusCode(HttpStatus.SC_OK)
            .contentType(JSON)
            .extract().response();

        JsonObject responsePoint = new JsonObject(response.getBody().asString());
        String endpointId = responsePoint.getString("id");
        assertNotNull(endpointId);

        UUID expectedWorkspaceId = KesselTestHelper.getDeterministicWorkspaceId(DEFAULT_ORG_ID);
        assertEndpointHasWorkspaceById(UUID.fromString(endpointId), expectedWorkspaceId);
    }

    /**
     * System endpoints (no org ID) must be assigned the system workspace
     * (created by migration V1.143.0) on creation, so that they do not depend
     * on the bootstrap process to get a workspace.
     */
    @Test
    void testSystemEndpointCreationAssignsSystemWorkspace() {
        SystemSubscriptionProperties properties = new SystemSubscriptionProperties();
        properties.setOnlyAdmins(true);

        Endpoint endpoint = endpointRepository.createSystemSubscriptionEndpoint(
            null, null, properties, EndpointType.EMAIL_SUBSCRIPTION, "system-endpoint-system-workspace"
        );

        UUID expectedWorkspaceId = workspaceRepository.getSystemWorkspace().getId();
        assertEquals(expectedWorkspaceId, getEndpointWorkspaceId(endpoint.getId()),
            "A system endpoint must be assigned the system workspace on creation");
    }

    /**
     * Updating an endpoint must not change its workspace: the update flow
     * never touches the org ID, so it must never touch the workspace either.
     * Backfilling unassigned endpoints is exclusively the bootstrap
     * process' job. This test guards that invariant.
     */
    @Test
    void testEndpointUpdatePreservesWorkspace() {
        Header identityHeader = mockIdentity();

        String originalName = "workspace-preserved-on-update";
        createWebhookEndpointViaApi(identityHeader, originalName);

        Endpoint before = getEndpointByName(originalName);
        assertNotNull(before.getWorkspace(), "The endpoint should have a workspace assigned on creation");
        UUID workspaceIdBefore = before.getWorkspace().getId();

        String updatedName = originalName + "-renamed";
        Endpoint update = new Endpoint();
        update.setType(WEBHOOK);
        update.setName(updatedName);
        update.setDescription("Updated by EndpointWorkspacePopulationTest");
        update.setEnabled(true);
        update.setProperties(buildWebhookProperties());

        given()
            .header(identityHeader)
            .when()
            .contentType(JSON)
            .pathParam("id", before.getId())
            .body(Json.encode(endpointMapper.toDTO(update)))
            .put("/endpoints/{id}")
            .then()
            .statusCode(HttpStatus.SC_OK);

        Endpoint after = getEndpointByName(updatedName);
        assertEquals(workspaceIdBefore, after.getWorkspace().getId(),
            "Updating an endpoint must not change its workspace");
    }

    // Helper methods

    private Header mockIdentity() {
        String identityHeaderValue = TestHelpers.encodeRHIdentityInfo(DEFAULT_ACCOUNT_ID, DEFAULT_ORG_ID, DEFAULT_USER);
        Header identityHeader = TestHelpers.createRHIdentityHeader(identityHeaderValue);
        MockServerConfig.addMockRbacAccess(identityHeaderValue, FULL_ACCESS);
        return identityHeader;
    }

    private WebhookProperties buildWebhookProperties() {
        WebhookProperties properties = new WebhookProperties();
        properties.setMethod(POST);
        properties.setDisableSslVerification(false);
        properties.setUrl("https://example.com/webhook");
        return properties;
    }

    private void createWebhookEndpointViaApi(Header identityHeader, String name) {
        WebhookProperties properties = buildWebhookProperties();

        Endpoint endpoint = new Endpoint();
        endpoint.setType(WEBHOOK);
        endpoint.setName(name);
        endpoint.setDescription("Created by EndpointWorkspacePopulationTest");
        endpoint.setEnabled(true);
        endpoint.setProperties(properties);

        given()
            .header(identityHeader)
            .when()
            .contentType(JSON)
            .body(Json.encode(endpointMapper.toDTO(endpoint)))
            .post("/endpoints")
            .then()
            .statusCode(HttpStatus.SC_OK)
            .contentType(JSON);
    }

    @Transactional
    void assertEndpointHasWorkspace(String endpointName, UUID expectedWorkspaceId) {
        Endpoint endpoint = entityManager.createQuery(
            "SELECT e FROM Endpoint e WHERE e.name = :name", Endpoint.class)
            .setParameter("name", endpointName)
            .getSingleResult();

        assertNotNull(endpoint.getWorkspace(), "Endpoint " + endpointName + " should have a workspace assigned");
        assertEquals(expectedWorkspaceId, endpoint.getWorkspace().getId(),
            "Endpoint " + endpointName + " should be assigned to the org's default workspace");
        assertEquals(DEFAULT_ORG_ID, endpoint.getWorkspace().getOrgId(),
            "The workspace row should belong to the endpoint's org");
    }

    @Transactional
    void assertEndpointHasWorkspaceById(UUID endpointId, UUID expectedWorkspaceId) {
        Endpoint endpoint = entityManager.find(Endpoint.class, endpointId);

        assertNotNull(endpoint.getWorkspace(), "Endpoint " + endpointId + " should have a workspace assigned");
        assertEquals(expectedWorkspaceId, endpoint.getWorkspace().getId(),
            "Endpoint " + endpointId + " should be assigned to the org's default workspace");
    }

    @Transactional
    Endpoint getEndpointByName(String endpointName) {
        return entityManager.createQuery(
            "SELECT e FROM Endpoint e LEFT JOIN FETCH e.workspace WHERE e.name = :name", Endpoint.class)
            .setParameter("name", endpointName)
            .getSingleResult();
    }

    @Transactional
    UUID getEndpointWorkspaceId(UUID endpointId) {
        Endpoint endpoint = entityManager.find(Endpoint.class, endpointId);
        return endpoint.getWorkspace() != null ? endpoint.getWorkspace().getId() : null;
    }
}
