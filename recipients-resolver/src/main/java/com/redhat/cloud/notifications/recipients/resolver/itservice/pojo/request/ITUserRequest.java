package com.redhat.cloud.notifications.recipients.resolver.itservice.pojo.request;

import com.redhat.cloud.notifications.recipients.resolver.FetchUsersFromExternalServices;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class ITUserRequest {

    public ITUserRequestBy by;
    public Include include;

    public ITUserRequest(String orgId, boolean adminsOnly, int firstResult, int maxResults) {
        final ITUserRequestBy by = new ITUserRequestBy();
        AllOf allOf = new AllOf();
        allOf.status = "enabled";
        allOf.accountId = orgId;

        if (adminsOnly) {
            PermissionCode permissionCode = new PermissionCode();
            permissionCode.value = FetchUsersFromExternalServices.ORG_ADMIN_PERMISSION;
            permissionCode.operand = "eq";
            allOf.permissionCode = permissionCode;
        }
        by.allOf = allOf;

        this.by = by;
        this.by.withPaging = buildPaging(firstResult, maxResults);

        this.include = buildInclude();
    }

    private ITUserRequest(ITUserRequestBy by, Include include) {
        this.by = by;
        this.include = include;
    }

    /**
     * Builds a request that looks users up by their internal username (userPrincipals), with
     * no org_id. Used to resolve internal users (Red Hat employees) that are not members of the
     * target organization.
     */
    public static ITUserRequest forUserPrincipals(Collection<String> userPrincipals, int firstResult, int maxResults) {
        final ITUserRequestBy by = new ITUserRequestBy();
        by.userPrincipals = new ArrayList<>(userPrincipals);
        // Restrict to enabled accounts so disabled/former Red Hat employees are excluded server-side.
        AllOf allOf = new AllOf();
        allOf.status = "enabled";
        by.allOf = allOf;
        by.withPaging = buildPaging(firstResult, maxResults);
        return new ITUserRequest(by, buildInclude());
    }

    private static WithPaging buildPaging(int firstResult, int maxResults) {
        WithPaging withPaging = new WithPaging();
        withPaging.firstResultIndex = firstResult;
        withPaging.maxResults = maxResults;
        return withPaging;
    }

    private static Include buildInclude() {
        Include include = new Include();
        include.allOf = List.of("authentications", "personal_information");

        List<AccountRelationship> accountRelationships = new ArrayList<>();
        AccountRelationship accountRelationship1 = new AccountRelationship();
        accountRelationship1.allOf = List.of("primary_email");

        final AccountRelationshipBy by1 = new AccountRelationshipBy();
        by1.active = true;
        accountRelationship1.by = by1;
        accountRelationships.add(accountRelationship1);
        include.accountRelationships = accountRelationships;

        return include;
    }
}
