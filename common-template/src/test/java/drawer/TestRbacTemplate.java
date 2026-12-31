package drawer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.redhat.cloud.notifications.ingress.Action;
import com.redhat.cloud.notifications.qute.templates.IntegrationType;
import com.redhat.cloud.notifications.qute.templates.TemplateDefinition;
import com.redhat.cloud.notifications.qute.templates.TemplateService;
import email.pojo.Environment;
import helpers.BaseTransformer;
import helpers.RbacTestHelpers;
import helpers.TestHelpers;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@QuarkusTest
class TestRbacTemplate {

    static final String RH_NEW_ROLE_AVAILABLE = "rh-new-role-available";
    static final String RH_PLATFORM_DEFAULT_ROLE_UPDATED = "rh-platform-default-role-updated";
    static final String RH_NON_PLATFORM_DEFAULT_ROLE_UPDATED = "rh-non-platform-default-role-updated";
    static final String CUSTOM_ROLE_CREATED = "custom-role-created";
    static final String CUSTOM_ROLE_UPDATED = "custom-role-updated";
    static final String CUSTOM_ROLE_DELETED = "custom-role-deleted";
    static final String RH_NEW_ROLE_ADDED_TO_DEFAULT_ACCESS = "rh-new-role-added-to-default-access";
    static final String RH_ROLE_REMOVED_FROM_DEFAULT_ACCESS = "rh-role-removed-from-default-access";
    static final String CUSTOM_DEFAULT_ACCESS_UPDATED = "custom-default-access-updated";
    static final String GROUP_CREATED = "group-created";
    static final String GROUP_UPDATED = "group-updated";
    static final String GROUP_DELETED = "group-deleted";
    static final String PLATFORM_DEFAULT_GROUP_TURNED_INTO_CUSTOM = "platform-default-group-turned-into-custom";
    static final String REQUEST_ACCESS = "request-access";
    static final String TAM_ACCESS_REQUEST = "rh-new-tam-request-created";

    @Inject
    TestHelpers testHelpers;

    @Inject
    TemplateService templateService;

    @Inject
    BaseTransformer baseTransformer;

    @Inject
    Environment environment;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @ValueSource(strings = { RH_NEW_ROLE_AVAILABLE, RH_PLATFORM_DEFAULT_ROLE_UPDATED, RH_NON_PLATFORM_DEFAULT_ROLE_UPDATED, CUSTOM_ROLE_CREATED, CUSTOM_ROLE_UPDATED, CUSTOM_ROLE_DELETED, RH_NEW_ROLE_ADDED_TO_DEFAULT_ACCESS, RH_ROLE_REMOVED_FROM_DEFAULT_ACCESS, CUSTOM_DEFAULT_ACCESS_UPDATED, GROUP_CREATED, GROUP_UPDATED, GROUP_DELETED, PLATFORM_DEFAULT_GROUP_TURNED_INTO_CUSTOM, REQUEST_ACCESS, TAM_ACCESS_REQUEST })
    @ParameterizedTest
    void testRenderedTemplates(final String eventType) {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(eventType, action);
        checkResult(eventType, result);
    }

    private void checkResult(String eventType, String result) {
        switch (eventType) {
            case RH_NEW_ROLE_AVAILABLE:
                assertEquals("Red Hat now provides the **[testRoleName](https://localhost/iam/user-access/roles/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)** role.", result);
                break;
            case RH_PLATFORM_DEFAULT_ROLE_UPDATED:
            case RH_NON_PLATFORM_DEFAULT_ROLE_UPDATED:
                assertEquals("Red Hat updated the **[testRoleName](https://localhost/iam/user-access/roles/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)** role.", result);
                break;
            case CUSTOM_ROLE_CREATED:
                assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** created the **[testRoleName](https://localhost/iam/user-access/roles/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)** custom role.", result);
                break;
            case CUSTOM_ROLE_UPDATED:
                assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** updated the **[testRoleName](https://localhost/iam/user-access/roles/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)** custom role.", result);
                break;
            case CUSTOM_ROLE_DELETED:
                assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** deleted the **testRoleName** custom role.", result);
                break;
            case RH_NEW_ROLE_ADDED_TO_DEFAULT_ACCESS:
                assertEquals("Red Hat added the **[myRole](https://localhost/iam/user-access/roles/detail/90d52d8b-614d-40f6-b073-1a88ee575f75?from=notifications&integration=drawer)** role to the Default access group.", result);
                break;
            case RH_ROLE_REMOVED_FROM_DEFAULT_ACCESS:
                assertEquals("Red Hat removed the **[myRole](https://localhost/iam/user-access/roles/detail/90d52d8b-614d-40f6-b073-1a88ee575f75?from=notifications&integration=drawer)** role from the Default access group.", result);
                break;
            case CUSTOM_DEFAULT_ACCESS_UPDATED:
                assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** updated the Custom default access group by adding the **[myRole](https://localhost/iam/user-access/roles/detail/90d52d8b-614d-40f6-b073-1a88ee575f75?from=notifications&integration=drawer)** to the group.", result);
                break;
            case GROUP_CREATED:
                assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** created the **[testRoleName](https://localhost/iam/user-access/groups/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)** group.", result);
                break;
            case GROUP_UPDATED:
                assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** updated the **[testRoleName](https://localhost/iam/user-access/groups/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)** group.", result);
                break;
            case GROUP_DELETED:
                assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** deleted the **testRoleName** group.", result);
                break;
            case PLATFORM_DEFAULT_GROUP_TURNED_INTO_CUSTOM:
                assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** changed the Default access group. The group is now called **[testRoleName](https://localhost/iam/user-access/groups/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)**.", result);
                break;
            case REQUEST_ACCESS:
                assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** requested access to **[https://console.redhat.com/stuff](https://console.redhat.com/stuff?from=notifications&integration=drawer)**.", result);
                break;
            case TAM_ACCESS_REQUEST:
                assertEquals("A Red Hat technical account manager requested access to your account. Go to [Red Hat Access Request](https://localhost/iam/user-access/access-requests?from=notifications&integration=drawer) to review the request.", result);
                break;
            default:
                break;
        }
    }

    @Test
    void testGroupCreatedDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(GROUP_CREATED, action, Locale.FRENCH);
        assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** a créé le groupe **[testRoleName](https://localhost/iam/user-access/groups/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)**.", result);
    }

    @Test
    void testCustomRoleCreatedDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(CUSTOM_ROLE_CREATED, action, Locale.FRENCH);
        assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** a créé le rôle personnalisé **[testRoleName](https://localhost/iam/user-access/roles/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)**.", result);
    }

    @Test
    void testCustomRoleUpdatedDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(CUSTOM_ROLE_UPDATED, action, Locale.FRENCH);
        assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** a mis à jour le rôle personnalisé **[testRoleName](https://localhost/iam/user-access/roles/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)**.", result);
    }

    @Test
    void testCustomRoleDeletedDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(CUSTOM_ROLE_DELETED, action, Locale.FRENCH);
        assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** a supprimé le rôle personnalisé **testRoleName**.", result);
    }

    @Test
    void testSystemRoleAvailableDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(RH_NEW_ROLE_AVAILABLE, action, Locale.FRENCH);
        assertEquals("Red Hat propose désormais le rôle **[testRoleName](https://localhost/iam/user-access/roles/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)**.", result);
    }

    @Test
    void testPlatformRoleUpdatedDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(RH_PLATFORM_DEFAULT_ROLE_UPDATED, action, Locale.FRENCH);
        assertEquals("Red Hat a mis à jour le rôle **[testRoleName](https://localhost/iam/user-access/roles/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)**.", result);
    }

    @Test
    void testNonPlatformRoleUpdatedDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(RH_NON_PLATFORM_DEFAULT_ROLE_UPDATED, action, Locale.FRENCH);
        assertEquals("Red Hat a mis à jour le rôle **[testRoleName](https://localhost/iam/user-access/roles/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)**.", result);
    }

    @Test
    void testRoleAddedToPlatformGroupDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(RH_NEW_ROLE_ADDED_TO_DEFAULT_ACCESS, action, Locale.FRENCH);
        assertEquals("Red Hat a ajouté le rôle **[myRole](https://localhost/iam/user-access/roles/detail/90d52d8b-614d-40f6-b073-1a88ee575f75?from=notifications&integration=drawer)** au groupe d'accès par défaut.", result);
    }

    @Test
    void testRoleRemovedFromPlatformGroupDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(RH_ROLE_REMOVED_FROM_DEFAULT_ACCESS, action, Locale.FRENCH);
        assertEquals("Red Hat a retiré le rôle **[myRole](https://localhost/iam/user-access/roles/detail/90d52d8b-614d-40f6-b073-1a88ee575f75?from=notifications&integration=drawer)** du groupe d'accès par défaut.", result);
    }

    @Test
    void testCustomPlatformGroupUpdatedDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(CUSTOM_DEFAULT_ACCESS_UPDATED, action, Locale.FRENCH);
        assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** a mis à jour le groupe d'accès par défaut personnalisé en ajoutant **[myRole](https://localhost/iam/user-access/roles/detail/90d52d8b-614d-40f6-b073-1a88ee575f75?from=notifications&integration=drawer)** au groupe.", result);
    }

    @Test
    void testGroupUpdatedDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(GROUP_UPDATED, action, Locale.FRENCH);
        assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** a mis à jour le groupe **[testRoleName](https://localhost/iam/user-access/groups/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)**.", result);
    }

    @Test
    void testGroupDeletedDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(GROUP_DELETED, action, Locale.FRENCH);
        assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** a supprimé le groupe **testRoleName**.", result);
    }

    @Test
    void testPlatformGroupToCustomDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(PLATFORM_DEFAULT_GROUP_TURNED_INTO_CUSTOM, action, Locale.FRENCH);
        assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** a modifié le groupe d'accès par défaut. Le groupe s'appelle désormais **[testRoleName](https://localhost/iam/user-access/groups/detail/616ace4f-6024-4197-868a-2d0a2ac61286?from=notifications&integration=drawer)**.", result);
    }

    @Test
    void testRequestAccessDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(REQUEST_ACCESS, action, Locale.FRENCH);
        assertEquals("**[testUser1](https://localhost/iam/user-access/users/detail/testUser1?from=notifications&integration=drawer)** a demandé l'accès à **[https://console.redhat.com/stuff](https://console.redhat.com/stuff?from=notifications&integration=drawer)**.", result);
    }

    @Test
    void testTamAccessRequestDrawerInFrench() {
        Action action = RbacTestHelpers.createRbacAction();
        String result = renderTemplate(TAM_ACCESS_REQUEST, action, Locale.FRENCH);
        assertEquals("Un gestionnaire de compte technique Red Hat a demandé l'accès à votre compte. Accédez à [Red Hat Access Request](https://localhost/iam/user-access/access-requests?from=notifications&integration=drawer) pour examiner la demande.", result);
    }

    String renderTemplate(final String eventType, final Action action) {
        TemplateDefinition templateConfig = new TemplateDefinition(IntegrationType.DRAWER, "console", "rbac", eventType);
        return testHelpers.renderTemplate(templateConfig, action);
    }

    @SuppressWarnings("unchecked")
    String renderTemplate(final String eventType, final Action action, final Locale locale) {
        TemplateDefinition templateConfig = new TemplateDefinition(IntegrationType.DRAWER, "console", "rbac", eventType);
        JsonObject data = baseTransformer.toJsonObject(action);
        Map<String, Object> dataAsMap = new HashMap<>();
        try {
            dataAsMap.put("data", objectMapper.readValue(data.encode(), Map.class));
            dataAsMap.put("environment", JsonObject.mapFrom(environment));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return templateService.renderTemplateWithCustomDataMap(templateConfig, dataAsMap, locale);
    }
}
