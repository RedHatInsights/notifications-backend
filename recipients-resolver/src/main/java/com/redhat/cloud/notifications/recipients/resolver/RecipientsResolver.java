package com.redhat.cloud.notifications.recipients.resolver;

import com.redhat.cloud.notifications.ingress.RecipientsAuthorizationCriterion;
import com.redhat.cloud.notifications.recipients.config.RecipientsResolverConfig;
import com.redhat.cloud.notifications.recipients.model.RecipientSettings;
import com.redhat.cloud.notifications.recipients.model.User;
import com.redhat.cloud.notifications.recipients.resolver.kessel.KesselService;
import io.quarkus.cache.CacheResult;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static java.util.stream.Collectors.toSet;

@ApplicationScoped
public class RecipientsResolver {

    @Inject
    RecipientsResolverConfig recipientsResolverConfig;

    @Inject
    FetchUsersFromExternalServices fetchingUsers;

    @Inject
    KesselService kesselLookupService;

    public Set<User> findRecipients(String orgId, Set<RecipientSettings> recipientSettings, Set<String> subscribers, Set<String> unsubscribers, boolean subscribedByDefault) {
        return findRecipients(orgId, recipientSettings, subscribers, unsubscribers, subscribedByDefault, null);
    }

    @CacheResult(cacheName = "find-recipients")
    public Set<User> findRecipients(String orgId, Set<RecipientSettings> recipientSettings, Set<String> subscribers, Set<String> unsubscribers, boolean subscribedByDefault, RecipientsAuthorizationCriterion recipientsAuthorizationCriterion) {
        Optional<Set<String>> requestUsersIntersection = extractRequestUsersIntersection(recipientSettings);
        Set<String> lowerCaseSubscribers = toLowerCaseOrEmpty(subscribers);
        Set<String> lowerCaseUnsubscribers = toLowerCaseOrEmpty(unsubscribers);

        Set<String> authorizedUserIds = new HashSet<>();
        if (recipientsResolverConfig.isUseKesselEnabled(orgId) && null != recipientsAuthorizationCriterion) {
            authorizedUserIds.addAll(findAuthorizedUsersWithCriterion(recipientsAuthorizationCriterion));
            Log.infof("Found %d authorized users in Kessel for orgId %s and criterion %s", authorizedUserIds.size(), orgId, recipientsAuthorizationCriterion);
        }

        final boolean applyKesselRestriction = recipientsAuthorizationCriterion != null && recipientsResolverConfig.isUseKesselEnabled(orgId);

        Set<User> recipients = recipientSettings.stream()
            .flatMap(r -> recipientUsers(orgId, r, requestUsersIntersection, lowerCaseSubscribers, lowerCaseUnsubscribers, subscribedByDefault, authorizedUserIds, applyKesselRestriction).stream())
            .collect(Collectors.toCollection(HashSet::new));

        recipients.addAll(resolveInternalUsers(orgId, recipientSettings, recipients));

        return recipients;
    }

    /**
     * Resolves internal users (Red Hat employees) explicitly targeted by the event. Unlike org
     * users, they are looked up with no org_id (by internal username) and are added unconditionally:
     * they are not members of the org, so the org-scoped filters (subscription / unsubscription /
     * user-intersection and the Kessel authorization restriction) do not apply to them. The IT
     * lookup already restricts them to @redhat.com addresses, and the feature is gated behind the
     * fetch-internal-users toggle.
     *
     * @param alreadyResolved the org recipients already resolved; internal users whose email already
     *                        appears there are dropped so a Red Hat employee who is also an org member
     *                        is not notified twice (User equality is by username, which differs between
     *                        the IT principal and the org username, but the email is the same).
     */
    private Set<User> resolveInternalUsers(String orgId, Set<RecipientSettings> recipientSettings, Set<User> alreadyResolved) {
        if (!recipientsResolverConfig.isFetchInternalUsersEnabled(orgId)) {
            return Collections.emptySet();
        }

        Set<String> internalUsernames = recipientSettings.stream()
            .map(RecipientSettings::getInternalUsernames)
            .filter(Objects::nonNull)
            .flatMap(Set::stream)
            .collect(toSet());

        if (internalUsernames.isEmpty()) {
            return Collections.emptySet();
        }

        Set<String> existingEmails = alreadyResolved.stream()
            .map(User::getEmail)
            .filter(Objects::nonNull)
            .map(email -> email.toLowerCase())
            .collect(toSet());

        Set<User> internalUsers = new HashSet<>(fetchingUsers.getUsersByUserPrincipals(internalUsernames));
        internalUsers.removeIf(user -> user.getEmail() != null && existingEmails.contains(user.getEmail().toLowerCase()));

        // Only the count is logged: the resolved usernames are Red Hat employee IT principals and
        // logging them would leak who a given org targeted into log aggregation systems.
        Log.infof("%d internal users resolved for org ID %s", internalUsers.size(), orgId);
        return internalUsers;
    }

    /**
     * A request is "internal only" when it targets internal users but carries no regular org-user
     * targeting (no users and no group). Such a request must not resolve to the whole org via the
     * empty-users fallback; only its internal users are notified.
     *
     * <p>This guard is intentionally independent of the {@code fetch-internal-users} toggle. When the
     * toggle is off, an internal-only request resolves to nobody rather than falling through to the
     * empty-users fallback. That is the deliberate safe choice: falling through would notify the whole
     * org (an internal-only block typically carries {@code ignoreUserPreferences=true}), turning a
     * message meant for a couple of Red Hat employees into an org-wide broadcast. Resolving to nobody
     * while the toggle is still rolling out is preferable to that over-notification, and is covered by
     * {@code testInternalOnlyRecipientResolvesToNobodyWhenFlagDisabled}.
     */
    private static boolean isInternalOnlyRequest(RecipientSettings request) {
        return request.getInternalUsernames() != null && !request.getInternalUsernames().isEmpty()
            && (request.getUsers() == null || request.getUsers().isEmpty())
            && request.getEffectiveGroupIds().isEmpty();
    }

    private Set<User> recipientUsers(String orgId, RecipientSettings request, Optional<Set<String>> requestUsersIntersection, Set<String> subscribers, Set<String> unsubscribers, boolean subscribedByDefault, final Set<String> authorizedUserIds, boolean applyKesselRestriction) {

        /*
         * A recipient block that only targets internal users (internal usernames set, but no regular
         * users and no group) must not fall back to the "empty users list = whole org" behaviour.
         * Its internal users are resolved separately in resolveInternalUsers(...).
         */
        if (isInternalOnlyRequest(request)) {
            /*
             * When the toggle is off, resolveInternalUsers(...) returns nothing, so this block resolves
             * to nobody. Log it so the silent drop is observable during the feature rollout window.
             */
            if (!recipientsResolverConfig.isFetchInternalUsersEnabled(orgId)) {
                Log.infof("Internal-only recipient block resolved to nobody for org ID %s: the fetch-internal-users toggle is disabled", orgId);
            }
            return Collections.emptySet();
        }

        /*
         * When:
         * - subscribedByDefault is false
         * - the user preferences should NOT be ignored
         * - the subscribers Set is empty
         * Then, we don't need to retrieve the users from the external service because we'll return an empty Set anyway.
         */
        if (!subscribedByDefault && !request.isIgnoreUserPreferences() && subscribers.isEmpty()) {
            return Collections.emptySet();
        }

        Set<UUID> groupIds = request.getEffectiveGroupIds();
        List<User> fetchedUsers;
        if (groupIds.isEmpty()) {
            fetchedUsers = fetchingUsers.getUsers(orgId, request.isAdminsOnly());
        } else {
            // A recipient block can target several groups; fetch each group's users (per-group cached)
            // and union them. Duplicates are collapsed by the HashSet built below.
            fetchedUsers = groupIds.stream()
                .flatMap(groupId -> fetchingUsers.getGroupUsers(orgId, request.isAdminsOnly(), groupId).stream())
                .collect(Collectors.toList());
        }

        // The fetched users are cached, so we need to create a new Set to avoid altering the cached data.
        Set<User> recipients = new HashSet<>(fetchedUsers);

        // We need to remove from the users Set the ones that do not qualify as recipients.
        recipients.removeIf(user -> {
            String lowerCaseUsername = user.getUsername().toLowerCase();

            /*
             * When there is a request users intersection, only the users from that intersection will qualify as recipients,
             * if we did fetch them from the external service. Any fetched users who are not included in the intersection are removed.
             */
            if (requestUsersIntersection.isPresent() && !requestUsersIntersection.get().contains(lowerCaseUsername)) {
                return true;
            }

            if (applyKesselRestriction && !authorizedUserIds.contains(user.getId())) {
                return true;
            }

            // Subscriptions are only considered if the user preferences are NOT ignored.
            if (!request.isIgnoreUserPreferences()) {
                if (subscribedByDefault) {
                    // When subscribedByDefault is true, we need to remove from the users anyone who unsubscribed.
                    return unsubscribers.contains(lowerCaseUsername);
                } else {
                    // When subscribedByDefault is false, we need to keep only subscribed users, by removing from the users anyone who DID NOT subscribe.
                    return !subscribers.contains(lowerCaseUsername);
                }
            }

            // The current user was not removed by any of the conditions above, so we'll keep them in the Set!
            return false;

        });
        Log.infof("%d recipients found for org ID %s: %s", recipients.size(), orgId, recipients.stream().map(User::getUsername).collect(Collectors.toSet()));
        return recipients;
    }

    private static Set<String> toLowerCaseOrEmpty(Set<String> usernames) {
        if (usernames == null) {
            return Collections.emptySet();
        } else {
            return usernames.stream()
                .map(String::toLowerCase)
                .collect(toSet());
        }
    }

    private static Optional<Set<String>> extractRequestUsersIntersection(Set<RecipientSettings> recipientSettings) {
        if (recipientSettings.stream().allMatch(rs -> rs.getUsers() == null || rs.getUsers().isEmpty())) {
            // If all users collections are null or empty, then there's no intersection.
            return Optional.empty();
        } else {
            Set<String> result = new HashSet<>();
            for (RecipientSettings rs : recipientSettings) {
                Set<String> requestUsers = toLowerCaseOrEmpty(rs.getUsers());
                /*
                 * The intersection is only performed if both collections are not empty.
                 * Otherwise, we're only retaining the elements of one of the collections.
                 */
                if (result.isEmpty()) {
                    result.addAll(requestUsers);
                } else if (!requestUsers.isEmpty()) {
                    // The intersection happens here.
                    result.retainAll(requestUsers);
                }
            }
            return Optional.of(result);
        }
    }

    private Set<String> findAuthorizedUsersWithCriterion(RecipientsAuthorizationCriterion externalAuthorizationCriteria) {
        Set<String> authorizedUsers = new HashSet<>();
        if (externalAuthorizationCriteria != null) {
            authorizedUsers = kesselLookupService.lookupSubjects(externalAuthorizationCriteria);
        }
        return authorizedUsers;
    }
}
