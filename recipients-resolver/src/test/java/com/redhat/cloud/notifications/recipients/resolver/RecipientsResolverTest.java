package com.redhat.cloud.notifications.recipients.resolver;

import com.redhat.cloud.notifications.ingress.RecipientsAuthorizationCriterion;
import com.redhat.cloud.notifications.ingress.Type;
import com.redhat.cloud.notifications.recipients.config.RecipientsResolverConfig;
import com.redhat.cloud.notifications.recipients.model.RecipientSettings;
import com.redhat.cloud.notifications.recipients.model.User;
import com.redhat.cloud.notifications.recipients.resolver.kessel.KesselService;
import io.quarkus.cache.Cache;
import io.quarkus.cache.CacheName;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static java.util.Collections.emptySet;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@QuarkusTest
public class RecipientsResolverTest {

    private static final String ORG_ID = "org-id-1";

    @Inject
    RecipientsResolver recipientsResolver;

    @InjectMock
    FetchUsersFromExternalServices fetchUsersFromExternalServices;

    @InjectMock
    KesselService kesselService;

    @InjectSpy
    RecipientsResolverConfig recipientsResolverConfig;

    @CacheName("find-recipients")
    Cache recipientsCache;

    User user1 = createUser("userId1", "user1", false);
    User user2 = createUser("userId2", "user2", false);
    User user3 = createUser("userId3", "user3", false);
    User admin1 = createUser("adminId1", "admin1", true);
    User admin2 = createUser("adminId2", "admin2", true);

    UUID group1 = UUID.randomUUID();
    UUID group2 = UUID.randomUUID();

    @BeforeEach
    void beforeEach() {

        // Setting mocks
        when(fetchUsersFromExternalServices.getUsers(
            eq(ORG_ID),
            eq(false)
        )).thenReturn(List.of(
            user1, user2, user3, admin1, admin2
        ));

        when(fetchUsersFromExternalServices.getUsers(
            eq(ORG_ID),
            eq(true)
        )).thenReturn(List.of(
            admin1, admin2
        ));

        when(fetchUsersFromExternalServices.getGroupUsers(
            eq(ORG_ID),
            eq(false),
            eq(group1)
        )).thenReturn(List.of(
            user1, admin1
        ));

        when(fetchUsersFromExternalServices.getGroupUsers(
            eq(ORG_ID),
            eq(true),
            eq(group1)
        )).thenReturn(List.of(
            admin1
        ));

        when(fetchUsersFromExternalServices.getGroupUsers(
            eq(ORG_ID),
            eq(false),
            eq(group2)
        )).thenReturn(List.of(
            user2, admin2
        ));

        when(fetchUsersFromExternalServices.getGroupUsers(
            eq(ORG_ID),
            eq(true),
            eq(group2)
        )).thenReturn(List.of(
            admin2
        ));

        recipientsCache.invalidateAll().await().indefinitely();
    }

    @Test
    void testNotSubscribedByDefaultAndDefaultSettings() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, false, null, emptySet())),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertEquals(Set.of(admin1, user1), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @ParameterizedTest
    @CsvSource({"true,false", "true,true", "false,true", "false,false"})
    void testNotSubscribedByDefaultAndAdminsOnlyWithOrWithoutKessel(boolean useKessel, boolean useJsonObjectAsAuthData) {
        RecipientsAuthorizationCriterion externalAuthorizationCriteria = null;
        // update Kessel feature flag only if use Kessel is true, to keep check on default behaviour
        if (useKessel) {
            when(recipientsResolverConfig.isUseKesselEnabled(anyString())).thenReturn(useKessel);
        }
        if (useJsonObjectAsAuthData) {
            Type kesselAssetType = new Type();
            kesselAssetType.setNamespace("namespace_test");
            kesselAssetType.setName("host");
            externalAuthorizationCriteria = new RecipientsAuthorizationCriterion();
            externalAuthorizationCriteria.setId("defaultId");
            externalAuthorizationCriteria.setRelation("relationship");
            externalAuthorizationCriteria.setType(kesselAssetType);
            when(kesselService.lookupSubjects(any())).thenReturn(Set.of("userId1", "adminId1"));
        }
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(true, false, null, emptySet())),
                Set.of("user1", "admin1"),
                emptySet(),
                false,
                externalAuthorizationCriteria
        );
        assertEquals(Set.of(admin1), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(true));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
        if (useKessel && useJsonObjectAsAuthData) {
            verify(kesselService, times(1)).lookupSubjects(any());
        } else {
            verifyNoInteractions(kesselService);
        }
    }

    private JsonObject buildKesselAssetType(String assetTypeName, String kesselNamespace) {
        JsonObject kesselType = new JsonObject();
        kesselType.put("name", assetTypeName);
        kesselType.put("namespace", kesselNamespace);
        return kesselType;
    }

    @Test
    void testNotSubscribedByDefaultAndIgnoreUserPreferences() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, true, null, emptySet())),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertEquals(Set.of(admin1, admin2, user1, user2, user3), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testNotSubscribedByDefaultAndAdminsOnlyAndIgnoreUserPreferences() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(true, true, null, emptySet())),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertEquals(Set.of(admin1, admin2), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(true));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testNotSubscribedByDefaultAndUsers() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, false, null,
                        Set.of(user1.getUsername(), user3.getUsername())
                )),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertEquals(Set.of(user1), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testNotSubscribedByDefaultAndIgnoreUserPreferencesAndUsers() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, true, null,
                        Set.of(user1.getUsername(), user3.getUsername())
                )),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertEquals(Set.of(user1, user3), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testNotSubscribedByDefaultAndAdminsOnlyAndUsers() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(true, false, null,
                        Set.of(user1.getUsername(), user3.getUsername(), admin1.getUsername(), admin2.getUsername())
                )),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertEquals(Set.of(admin1), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(true));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testNotSubscribedByDefaultAndAdminsOnlyAndIgnoreUserPreferencesAndUsers() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(true, true, null,
                        Set.of(user1.getUsername(), user3.getUsername(), admin1.getUsername(), admin2.getUsername())
                )),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertEquals(Set.of(admin1, admin2), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(true));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testNotSubscribedByDefaultAndSeveralSettings1() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(
                        new RecipientSettings(false, false, null, emptySet()),
                        new RecipientSettings(true, true, null, emptySet())
                ),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertEquals(Set.of(admin1, admin2, user1), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(true));
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testNotSubscribedByDefaultAndSeveralSettings2() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(
                        new RecipientSettings(false, true, null, emptySet()),
                        new RecipientSettings(true, true, null, emptySet())
                ),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertEquals(Set.of(admin1, admin2, user1, user2, user3), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(true));
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testNotSubscribedByDefaultAndGroup1() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, false, group1, emptySet())),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertEquals(Set.of(admin1, user1), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getGroupUsers(eq(ORG_ID), eq(false), eq(group1));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testNotSubscribedByDefaultAndAdminsOnlyAndGroup1() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(true, false, group1, emptySet())),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertEquals(Set.of(admin1), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getGroupUsers(eq(ORG_ID), eq(true), eq(group1));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testNotSubscribedByDefaultAndGroup2() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, false, group2, emptySet())),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertTrue(recipients.isEmpty());
        verify(fetchUsersFromExternalServices, times(1)).getGroupUsers(eq(ORG_ID), eq(false), eq(group2));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    public void testNotSubscribedByDefaultAndIgnoreUserPreferencesAndGroup2() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, true, group2, emptySet())),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );
        assertEquals(Set.of(admin2, user2), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getGroupUsers(eq(ORG_ID), eq(false), eq(group2));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testNotSubscribedByDefaultAndIgnoreUserPreferencesAndMultipleGroups() {
        // A shared user that belongs to both targeted groups, to prove duplicates are collapsed.
        User sharedUser = createUser("sharedId", "shareduser", false);
        when(fetchUsersFromExternalServices.getGroupUsers(
                eq(ORG_ID),
                eq(false),
                eq(group1)
        )).thenReturn(List.of(user1, admin1, sharedUser));
        when(fetchUsersFromExternalServices.getGroupUsers(
                eq(ORG_ID),
                eq(false),
                eq(group2)
        )).thenReturn(List.of(user2, admin2, sharedUser));

        RecipientSettings settings = new RecipientSettings(false, true, null, emptySet());
        settings.setGroupIds(Set.of(group1, group2));

        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(settings),
                Set.of("user1", "admin1"),
                emptySet(),
                false
        );

        // Users from both groups are unioned, and the user present in both groups appears only once.
        assertEquals(Set.of(user1, admin1, user2, admin2, sharedUser), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getGroupUsers(eq(ORG_ID), eq(false), eq(group1));
        verify(fetchUsersFromExternalServices, times(1)).getGroupUsers(eq(ORG_ID), eq(false), eq(group2));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndDefaultSettings() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, false, null, emptySet())),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertEquals(Set.of(admin2, user2, user3), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndAdminsOnly() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(true, false, null, emptySet())),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertEquals(Set.of(admin2), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(true));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndIgnoreUserPreferences() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, true, null, emptySet())),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertEquals(Set.of(admin1, admin2, user1, user2, user3), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndAdminsOnlyAndIgnoreUserPreferences() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(true, true, null, emptySet())),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertEquals(Set.of(admin1, admin2), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(true));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndUsers() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, false, null,
                        Set.of(user1.getUsername(), user3.getUsername())
                )),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertEquals(Set.of(user3), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndIgnoreUserPreferencesAndUsers() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, true, null,
                        Set.of(user1.getUsername(), user3.getUsername())
                )),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertEquals(Set.of(user1, user3), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndAdminsOnlyAndUsers() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(true, false, null,
                        Set.of(user1.getUsername(), user3.getUsername(), admin1.getUsername(), admin2.getUsername())
                )),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertEquals(Set.of(admin2), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(true));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndAdminsOnlyAndIgnoreUserPreferencesAndUsers() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(true, true, null,
                        Set.of(user1.getUsername(), user3.getUsername(), admin1.getUsername(), admin2.getUsername())
                )),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertEquals(Set.of(admin1, admin2), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(true));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndSeveralSettings1() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(
                        new RecipientSettings(false, false, null, emptySet()),
                        new RecipientSettings(true, true, null, emptySet())
                ),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertEquals(Set.of(admin1, admin2, user2, user3), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(true));
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndSeveralSettings2() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(
                        new RecipientSettings(false, true, null, emptySet()),
                        new RecipientSettings(true, true, null, emptySet())
                ),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertEquals(Set.of(admin1, admin2, user1, user2, user3), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(true));
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndGroup1() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, false, group1, emptySet())),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertTrue(recipients.isEmpty());
        verify(fetchUsersFromExternalServices, times(1)).getGroupUsers(eq(ORG_ID), eq(false), eq(group1));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndAdminsOnlyAndGroup1() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(true, false, group1, emptySet())),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertTrue(recipients.isEmpty());
        verify(fetchUsersFromExternalServices, times(1)).getGroupUsers(eq(ORG_ID), eq(true), eq(group1));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    public void testSubscribedByDefaultAndIgnoreUserPreferencesAndGroup1() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, true, group1, emptySet())),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertEquals(Set.of(admin1, user1), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getGroupUsers(eq(ORG_ID), eq(false), eq(group1));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testSubscribedByDefaultAndGroup2() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, false, group2, emptySet())),
                emptySet(),
                Set.of("user1", "admin1"),
                true
        );
        assertEquals(Set.of(admin2, user2), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getGroupUsers(eq(ORG_ID), eq(false), eq(group2));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testRequestUsersIntersection() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(
                        new RecipientSettings(false, false, null, emptySet()),
                        new RecipientSettings(false, false, null, Set.of(user2.getUsername(), user3.getUsername()))
                ),
                Set.of("user1", "user2", "user3", "admin1", "admin2"),
                emptySet(),
                false
        );
        assertEquals(Set.of(user2, user3), recipients);
        verify(fetchUsersFromExternalServices, times(2)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testRequestUsersIntersectionAndIgnoreUserPreferences() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(
                        new RecipientSettings(false, true, null, emptySet()),
                        new RecipientSettings(false, true, null, Set.of(user2.getUsername(), user3.getUsername()))
                ),
                Set.of("user1", "user3"),
                emptySet(),
                false
        );
        assertEquals(Set.of(user2, user3), recipients);
        verify(fetchUsersFromExternalServices, times(2)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testRequestUsersIntersectionAndDisjointSets() {
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(
                        new RecipientSettings(false, false, null, Set.of(user1.getUsername())),
                        new RecipientSettings(false, false, null, Set.of(user2.getUsername(), user3.getUsername()))
                ),
                Set.of("user1", "user2", "user3", "admin1", "admin2"),
                emptySet(),
                false
        );
        assertTrue(recipients.isEmpty());
        verify(fetchUsersFromExternalServices, times(2)).getUsers(eq(ORG_ID), eq(false));
        verifyNoMoreInteractions(fetchUsersFromExternalServices);
    }

    @Test
    void testInternalUsersAreAddedBypassingSubscriptionFiltering() {
        when(recipientsResolverConfig.isFetchInternalUsersEnabled(anyString())).thenReturn(true);
        User internalUser = createUser("rhId1", "rhuser1", false);
        when(fetchUsersFromExternalServices.getUsersByUserPrincipals(Set.of("rhuser1"))).thenReturn(List.of(internalUser));

        // subscribedByDefault=false, ignoreUserPreferences=false and no subscribers => the org users
        // short-circuit to an empty set. Internal users must still be returned, proving they bypass
        // subscription filtering.
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, false, null, emptySet(), Set.of("rhuser1"))),
                emptySet(),
                emptySet(),
                false
        );

        assertEquals(Set.of(internalUser), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsersByUserPrincipals(Set.of("rhuser1"));
    }

    @Test
    void testInternalOnlyRecipientSuppressesWholeOrgFallback() {
        when(recipientsResolverConfig.isFetchInternalUsersEnabled(anyString())).thenReturn(true);
        User internalUser = createUser("rhId1", "rhuser1", false);
        when(fetchUsersFromExternalServices.getUsersByUserPrincipals(Set.of("rhuser1"))).thenReturn(List.of(internalUser));

        // ignoreUserPreferences=true with empty users would normally resolve the whole org. Because this
        // block only targets internal users, the org fallback must be suppressed: only rhuser1 is returned.
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, true, null, emptySet(), Set.of("rhuser1"))),
                emptySet(),
                emptySet(),
                false
        );

        assertEquals(Set.of(internalUser), recipients);
        verify(fetchUsersFromExternalServices, never()).getUsers(eq(ORG_ID), anyBoolean());
        verify(fetchUsersFromExternalServices, times(1)).getUsersByUserPrincipals(Set.of("rhuser1"));
    }

    @Test
    void testBlockWithRegularAndInternalUsersResolvesBoth() {
        when(recipientsResolverConfig.isFetchInternalUsersEnabled(anyString())).thenReturn(true);
        User internalUser = createUser("rhId1", "rhuser1", false);
        when(fetchUsersFromExternalServices.getUsersByUserPrincipals(Set.of("rhuser1"))).thenReturn(List.of(internalUser));

        // The block also targets the regular user "user1", so it is not internal-only: org resolution
        // runs (filtered to user1) and the internal user is added on top.
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, true, null, Set.of(user1.getUsername()), Set.of("rhuser1"))),
                emptySet(),
                emptySet(),
                false
        );

        assertEquals(Set.of(user1, internalUser), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verify(fetchUsersFromExternalServices, times(1)).getUsersByUserPrincipals(Set.of("rhuser1"));
    }

    @Test
    void testInternalUserDedupedByEmailAgainstOrgUser() {
        when(recipientsResolverConfig.isFetchInternalUsersEnabled(anyString())).thenReturn(true);

        // Org member who is a Red Hat employee (resolved via the regular org path).
        User orgEmployee = createUser("orgId9", "org-emp", false);
        orgEmployee.setEmail("dup@redhat.com");
        when(fetchUsersFromExternalServices.getUsers(eq(ORG_ID), eq(false))).thenReturn(List.of(orgEmployee));

        // The same person resolved via the internal lookup: different (IT principal) username, same email.
        User internalDup = createUser("itId9", "it-principal", false);
        internalDup.setEmail("dup@redhat.com");
        when(fetchUsersFromExternalServices.getUsersByUserPrincipals(Set.of("it-principal"))).thenReturn(List.of(internalDup));

        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, true, null, Set.of("org-emp"), Set.of("it-principal"))),
                emptySet(),
                emptySet(),
                false
        );

        // The internal duplicate is dropped (same email as the resolved org member).
        assertEquals(Set.of(orgEmployee), recipients);
    }

    @Test
    void testInternalOnlyRecipientResolvesToNobodyWhenFlagDisabled() {
        when(recipientsResolverConfig.isFetchInternalUsersEnabled(anyString())).thenReturn(false);

        // Flag off: internal users are not resolved, and the org fallback stays suppressed for an
        // internal-only block, so nobody is notified (the whole org is never blasted).
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(false, true, null, emptySet(), Set.of("rhuser1"))),
                emptySet(),
                emptySet(),
                false
        );

        assertTrue(recipients.isEmpty());
        verify(fetchUsersFromExternalServices, never()).getUsers(eq(ORG_ID), anyBoolean());
        verify(fetchUsersFromExternalServices, never()).getUsersByUserPrincipals(any());
    }

    @Test
    void testSeparateInternalOnlyAndRegularBlocksResolveIndependently() {
        when(recipientsResolverConfig.isFetchInternalUsersEnabled(anyString())).thenReturn(true);
        User internalUser = createUser("rhId1", "rhuser1", false);
        when(fetchUsersFromExternalServices.getUsersByUserPrincipals(Set.of("rhuser1"))).thenReturn(List.of(internalUser));
        when(fetchUsersFromExternalServices.getUsers(eq(ORG_ID), eq(false))).thenReturn(List.of(user1));

        // Two separate blocks in the same call: one internal-only (empty users) and one regular. The
        // internal-only block must not trigger the whole-org fallback; the regular block resolves org
        // users normally, and the internal user is aggregated from the internal-only block.
        RecipientSettings internalOnlyBlock = new RecipientSettings(false, true, null, emptySet(), Set.of("rhuser1"));
        RecipientSettings regularBlock = new RecipientSettings(false, true, null, Set.of(user1.getUsername()), null);

        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(internalOnlyBlock, regularBlock),
                emptySet(),
                emptySet(),
                false
        );

        assertEquals(Set.of(user1, internalUser), recipients);
        verify(fetchUsersFromExternalServices, times(1)).getUsers(eq(ORG_ID), eq(false));
        verify(fetchUsersFromExternalServices, times(1)).getUsersByUserPrincipals(Set.of("rhuser1"));
    }

    @Test
    void testInternalOnlyRecipientWithAdminsOnlySuppressesWholeOrgAdminFallback() {
        when(recipientsResolverConfig.isFetchInternalUsersEnabled(anyString())).thenReturn(true);
        User internalUser = createUser("rhId1", "rhuser1", false);
        when(fetchUsersFromExternalServices.getUsersByUserPrincipals(Set.of("rhuser1"))).thenReturn(List.of(internalUser));

        // adminsOnly=true with empty users would normally resolve the whole org's admins. Because this
        // block only targets internal users, the org fallback must be suppressed: only rhuser1 is returned
        // and no admin lookup is performed.
        Set<User> recipients = recipientsResolver.findRecipients(
                ORG_ID,
                Set.of(new RecipientSettings(true, false, null, emptySet(), Set.of("rhuser1"))),
                emptySet(),
                emptySet(),
                false
        );

        assertEquals(Set.of(internalUser), recipients);
        verify(fetchUsersFromExternalServices, never()).getUsers(eq(ORG_ID), anyBoolean());
        verify(fetchUsersFromExternalServices, times(1)).getUsersByUserPrincipals(Set.of("rhuser1"));
    }

    public User createUser(String userId, String username, boolean isAdmin) {
        User user = new User();
        user.setUsername(username);
        user.setAdmin(isAdmin);
        user.setId(userId);
        return user;
    }
}
