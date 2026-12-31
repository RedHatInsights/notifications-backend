package com.redhat.cloud.notifications.qute.templates.i18n;

import io.quarkus.qute.i18n.Message;
import io.quarkus.qute.i18n.MessageBundle;

@MessageBundle("rbac")
public interface RbacMessages {

    // --- Shared ---

    @Message("User Access - Console")
    String userAccessConsoleTitle();

    @Message("User Access")
    String userAccessButtonLabel();

    // --- custom-role-created ---

    @Message("Custom role created")
    String customRoleCreatedTitle();

    @Message("{userLink} created the {roleLink} custom role.")
    String customRoleCreatedBody(String userLink, String roleLink);

    // --- custom-role-updated ---

    @Message("Custom role updated")
    String customRoleUpdatedTitle();

    @Message("{userLink} updated the {roleLink} custom role.")
    String customRoleUpdatedBody(String userLink, String roleLink);

    // --- custom-role-deleted ---

    @Message("Custom role deleted")
    String customRoleDeletedTitle();

    @Message("{userLink} deleted the {roleName} custom role.")
    String customRoleDeletedBody(String userLink, String roleName);

    // --- rh-new-role-available ---

    @Message("New Red Hat role available")
    String systemRoleAvailableTitle();

    @Message("Red Hat now provides the {roleLink} role.")
    String systemRoleAvailableBody(String roleLink);

    // --- rh-platform-default-role-updated ---

    @Message("Red Hat role in Default access group updated")
    String platformRoleUpdatedTitle();

    @Message("Red Hat updated the {roleLink} role.")
    String platformRoleUpdatedBody(String roleLink);

    @Message("The role belongs to the Default access group and permissions are inherited by all users within your account.")
    String platformRoleUpdatedNote();

    // --- rh-non-platform-default-role-updated ---

    @Message("Red Hat role not in default access group updated")
    String nonPlatformRoleUpdatedTitle();

    @Message("The role does not belong to the Default access group.")
    String nonPlatformRoleUpdatedNote();

    // --- rh-new-role-added-to-default-access ---

    @Message("New Red Hat role added to default access group")
    String roleAddedToPlatformGroupTitle();

    @Message("Red Hat added the {roleLink} role to the Default access group.")
    String roleAddedToPlatformGroupBody(String roleLink);

    // --- rh-role-removed-from-default-access ---

    @Message("Red Hat role removed from Default access group")
    String roleRemovedFromPlatformGroupTitle();

    @Message("Red Hat removed the {roleLink} role from the Default access group.")
    String roleRemovedFromPlatformGroupBody(String roleLink);

    // --- custom-default-access-updated ---

    @Message("Custom default access group updated")
    String customPlatformGroupUpdatedTitle();

    @Message("{userLink} updated the Custom default access group by adding the {roleLink} to the group.")
    String customPlatformGroupUpdatedBodyAdded(String userLink, String roleLink);

    @Message("{userLink} updated the Custom default access group by removing the {roleLink} from the group.")
    String customPlatformGroupUpdatedBodyRemoved(String userLink, String roleLink);

    // --- group-created ---

    @Message("Group created")
    String groupCreatedTitle();

    @Message("{userLink} created the {groupLink} group.")
    String groupCreatedBody(String userLink, String groupLink);

    // --- group-updated ---

    @Message("Group updated")
    String groupUpdatedTitle();

    @Message("{userLink} updated the {groupLink} group.")
    String groupUpdatedBody(String userLink, String groupLink);

    @Message("{roleLink} role was added to the group.")
    String roleAddedToGroup(String roleLink);

    @Message("{roleLink} role was removed from the group.")
    String roleRemovedFromGroup(String roleLink);

    @Message("{principalLink} user was added to the group.")
    String userAddedToGroup(String principalLink);

    @Message("{principalLink} user was removed from the group.")
    String userRemovedFromGroup(String principalLink);

    // --- group-deleted ---

    @Message("Group deleted")
    String groupDeletedTitle();

    @Message("{userLink} deleted the {groupName} group.")
    String groupDeletedBody(String userLink, String groupName);

    // --- platform-default-group-turned-into-custom ---

    @Message("Platform default group turned into custom")
    String platformGroupToCustomTitle();

    @Message("{userLink} changed the Default access group. The group is now called {groupLink}.")
    String platformGroupToCustomBody(String userLink, String groupLink);

    @Message("and will be managed by the Organization Administrator. It will receive no further updates from Red Hat Hybrid Cloud Console.")
    String platformGroupToCustomEmailNote();

    // --- request-access ---

    @Message("Access requested")
    String requestAccessTitle();

    @Message("{userLink} requested access to {urlLink}.")
    String requestAccessDrawerBody(String userLink, String urlLink);

    @Message("A user within your organization requested access to a page or feature on console.redhat.com.")
    String requestAccessIntro();

    @Message("User''s Request:")
    String requestAccessUserRequestLabel();

    @Message("URL Path:")
    String requestAccessUrlPathLabel();

    @Message("Username:")
    String requestAccessUsernameLabel();

    @Message("Email Address:")
    String requestAccessEmailLabel();

    @Message("Message from User:")
    String requestAccessMessageLabel();

    @Message("Action Required:")
    String requestAccessActionRequired();

    @Message("Granting Access:")
    String requestAccessGrantingTitle();

    @Message("To grant access, please log in to the console and add the user to the appropriate {groupsLink} Groups.")
    String requestAccessGrantingBody(String groupsLink);

    @Message("Denying Access:")
    String requestAccessDenyingTitle();

    @Message("To deny access, contact the user directly to explain the reason for the denial and offer alternative solutions if available.")
    String requestAccessDenyingBody();

    // --- rh-new-tam-request-created ---

    @Message("New TAM access request")
    String tamAccessRequestTitle();

    @Message("A Red Hat technical account manager requested access to your account.")
    String tamAccessRequestBody();

    @Message("Go to {accessRequestsLink} to review the request.")
    String tamAccessRequestReview(String accessRequestsLink);

    @Message("Red Hat Access Request")
    String tamAccessRequestLinkLabel();

    @Message("Red Hat Access Requests")
    String tamAccessRequestsLinkLabel();
}
