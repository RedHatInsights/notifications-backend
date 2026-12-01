package com.redhat.cloud.notifications.routers.handlers.endpoint;

import com.redhat.cloud.notifications.Json;
import com.redhat.cloud.notifications.MockServerConfig;
import com.redhat.cloud.notifications.TestHelpers;
import com.redhat.cloud.notifications.TestLifecycleManager;
import com.redhat.cloud.notifications.db.DbIsolatedTest;
import com.redhat.cloud.notifications.db.repositories.EndpointRepository;
import com.redhat.cloud.notifications.db.repositories.WorkspaceRepository;
import com.redhat.cloud.notifications.models.Endpoint;
import com.redhat.cloud.notifications.models.EndpointType;
import com.redhat.cloud.notifications.models.SystemSubscriptionProperties;
import com.redhat.cloud.notifications.models.Workspace;
import com.redhat.cloud.notifications.models.dto.v1.endpoint.EndpointDTO;
import com.redhat.cloud.notifications.models.dto.v1.endpoint.EndpointTypeDTO;
import com.redhat.cloud.notifications.models.dto.v1.endpoint.properties.SystemSubscriptionPropertiesDTO;
import com.redhat.cloud.notifications.routers.models.RequestSystemSubscriptionProperties;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.RestAssured;
import io.restassured.http.Header;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.apache.http.HttpStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.redhat.cloud.notifications.MockServerConfig.RbacAccess.FULL_ACCESS;
import static com.redhat.cloud.notifications.TestConstants.API_INTEGRATIONS_V_1_0;
import static com.redhat.cloud.notifications.TestConstants.DEFAULT_ACCOUNT_ID;
import static com.redhat.cloud.notifications.TestConstants.DEFAULT_ORG_ID;
import static com.redhat.cloud.notifications.TestConstants.DEFAULT_USER;
import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests the endpoint creation flows when the workspace auto-assignment is
 * disabled (notifications.workspace.auto-assign.enabled=false). That is the
 * default configuration, meant for environments where the workspaces are not
 * available or not supported yet: the endpoints must be created without a
 * workspace assignment, exactly as they were before RHCLOUD-52400, and no RBAC
 * workspace lookup must be attempted.
 *
 * The system workspace assignment (org_id IS NULL endpoints) is not gated by
 * the flag: it does not depend on RBAC and mirrors what migration V1.143.0
 * and the workspace bootstrap already do.
 */
@QuarkusTest
@TestProfile(WorkspaceAutoAssignDisabledTest.AutoAssignDisabledProfile.class)
@QuarkusTestResource(TestLifecycleManager.class)
public class WorkspaceAutoAssignDisabledTest extends DbIsolatedTest {

    /**
     * Disables the workspace auto-assignment. The test profile config
     * overrides take precedence over the %test properties from
     * application.properties, which enable it for the rest of the tests.
     */
    public static class AutoAssignDisabledProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("notifications.workspace.auto-assign.enabled", "false");
        }
    }

    @Inject
    EndpointRepository endpointRepository;

    @Inject
    WorkspaceRepository workspaceRepository;

    @Inject
    EntityManager entityManager;

    @BeforeEach
    void beforeEach() {
        RestAssured.basePath = API_INTEGRATIONS_V_1_0;
    }

    @Test
    void testCreateEndpointWithoutWorkspaceAssignment() {
        String identityHeaderValue = TestHelpers.encodeRHIdentityInfo(DEFAULT_ACCOUNT_ID, DEFAULT_ORG_ID, DEFAULT_USER);
        Header identityHeader = TestHelpers.createRHIdentityHeader(identityHeaderValue);

        MockServerConfig.addMockRbacAccess(identityHeaderValue, FULL_ACCESS);

        // An email subscription endpoint is used to avoid any interaction
        // with the Sources service.
        SystemSubscriptionPropertiesDTO properties = new SystemSubscriptionPropertiesDTO();
        properties.setOnlyAdmins(true);

        EndpointDTO ep = new EndpointDTO();
        ep.setType(EndpointTypeDTO.EMAIL_SUBSCRIPTION);
        ep.setName("endpoint without workspace");
        ep.setDescription("created while the workspace auto-assignment is disabled");
        ep.setEnabled(true);
        ep.setProperties(properties);

        Response response = given()
            .header(identityHeader)
            .when()
            .contentType(JSON)
            .body(Json.encode(ep))
            .post("/endpoints")
            .then()
            .statusCode(HttpStatus.SC_OK)
            .contentType(JSON)
            .extract().response();

        UUID endpointId = Json.decodeValue(response.getBody().asString(), EndpointDTO.class).getId();
        assertNotNull(endpointId);

        // The endpoint was created, but without a workspace assignment...
        assertNull(getEndpointWorkspaceId(endpointId), "No workspace should be assigned when the auto-assignment is disabled");

        // ...and no workspace record was created for the org.
        assertNull(getWorkspaceByOrgId(DEFAULT_ORG_ID), "No workspace record should be created when the auto-assignment is disabled");
    }

    @Test
    void testCreateSystemSubscriptionEndpointWithoutWorkspaceAssignment() {
        String identityHeaderValue = TestHelpers.encodeRHIdentityInfo(DEFAULT_ACCOUNT_ID, DEFAULT_ORG_ID, DEFAULT_USER);
        Header identityHeader = TestHelpers.createRHIdentityHeader(identityHeaderValue);

        MockServerConfig.addMockRbacAccess(identityHeaderValue, FULL_ACCESS);

        RequestSystemSubscriptionProperties requestProps = new RequestSystemSubscriptionProperties();
        requestProps.setOnlyAdmins(true);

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

        UUID endpointId = Json.decodeValue(response.getBody().asString(), EndpointDTO.class).getId();
        assertNotNull(endpointId);

        assertNull(getEndpointWorkspaceId(endpointId), "No workspace should be assigned when the auto-assignment is disabled");
        assertNull(getWorkspaceByOrgId(DEFAULT_ORG_ID), "No workspace record should be created when the auto-assignment is disabled");
    }

    /**
     * The system workspace assignment is deliberately not gated by the flag:
     * it does not depend on RBAC, and migration V1.143.0 plus the workspace
     * bootstrap already assign system endpoints to the system workspace in
     * every environment.
     */
    @Test
    void testSystemEndpointsStillGetSystemWorkspace() {
        Endpoint systemEndpoint = endpointRepository.createSystemSubscriptionEndpoint(null, null, new SystemSubscriptionProperties(), EndpointType.EMAIL_SUBSCRIPTION, "system endpoint while auto-assignment is disabled");

        assertNotNull(systemEndpoint.getWorkspace(), "System endpoints should keep getting the system workspace when the auto-assignment is disabled");
        assertEquals(workspaceRepository.getSystemWorkspace().getId(), systemEndpoint.getWorkspace().getId());
    }

    @Transactional
    UUID getEndpointWorkspaceId(UUID endpointId) {
        Endpoint endpoint = entityManager.find(Endpoint.class, endpointId);
        return endpoint.getWorkspace() != null ? endpoint.getWorkspace().getId() : null;
    }

    @Transactional
    Workspace getWorkspaceByOrgId(String orgId) {
        return entityManager.createQuery("SELECT w FROM Workspace w WHERE w.orgId = :orgId", Workspace.class)
            .setParameter("orgId", orgId)
            .getResultStream()
            .findFirst()
            .orElse(null);
    }
}
