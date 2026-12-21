package com.redhat.cloud.notifications.recipients.resolver.itservice.pojo.request;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.redhat.cloud.notifications.recipients.resolver.FetchUsersFromExternalServices;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@QuarkusTest
class ITUserRequestTest {

    private final ITUserRequest testee = new ITUserRequest("someOrgId", true, 0, 101);

    @Test
    void shouldSetPermissionCodeWhenAdminsOnly() {
        assertEquals("eq", testee.by.allOf.permissionCode.operand);
        assertEquals(FetchUsersFromExternalServices.ORG_ADMIN_PERMISSION, testee.by.allOf.permissionCode.value);
    }

    @Test
    void shouldSetAuthenticationsAndPersonalInformation() {
        assertEquals(List.of("authentications", "personal_information"), testee.include.allOf);
    }

    @Test
    void shouldSetPrimaryEmail() {
        assertEquals(List.of("primary_email"), testee.include.accountRelationships.get(0).allOf);
    }

    @Test
    void shouldHaveStatusEnabled() {
        assertEquals("enabled", testee.by.allOf.status);
    }

    @Test
    void shouldContainOrgIdAsAccountId() {
        assertEquals("someOrgId", testee.by.allOf.accountId);
        assertNull(testee.by.allOf.ebsAccountNumber);
    }

    @Test
    void forUserPrincipalsShouldSetUserPrincipalsWithoutAllOf() {
        ITUserRequest request = ITUserRequest.forUserPrincipals(List.of("username-abc"), 0, 1000);

        assertEquals(List.of("username-abc"), request.by.userPrincipals);
        // No allOf criteria — enabled account filtering is handled by buildInclude().
        assertNull(request.by.allOf);
        assertEquals(0, request.by.withPaging.firstResultIndex);
        assertEquals(1000, request.by.withPaging.maxResults);
    }

    @Test
    void forUserPrincipalsShouldKeepSameIncludeBlock() {
        ITUserRequest request = ITUserRequest.forUserPrincipals(List.of("username-abc"), 0, 1000);

        assertEquals(List.of("authentications", "personal_information"), request.include.allOf);
        assertEquals(List.of("primary_email"), request.include.accountRelationships.get(0).allOf);
        assertEquals(true, request.include.accountRelationships.get(0).by.active);
    }

    @Test
    void forUserPrincipalsShouldSerializeToValidatedBody() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper();
        ITUserRequest request = ITUserRequest.forUserPrincipals(List.of("username-abc"), 0, 1000);

        String expected = "{\"by\":{\"userPrincipals\":[\"username-abc\"],"
            + "\"withPaging\":{\"firstResultIndex\":0,\"maxResults\":1000}},"
            + "\"include\":{\"allOf\":[\"authentications\",\"personal_information\"],"
            + "\"accountRelationships\":[{\"allOf\":[\"primary_email\"],\"by\":{\"active\":true}}]}}";

        assertEquals(objectMapper.readTree(expected), objectMapper.valueToTree(request));
    }
}
