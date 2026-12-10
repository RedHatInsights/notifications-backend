package com.redhat.cloud.notifications.recipients.resolver;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.redhat.cloud.notifications.recipients.config.RecipientsResolverConfig;
import com.redhat.cloud.notifications.recipients.model.User;
import com.redhat.cloud.notifications.recipients.resolver.itservice.ITUserService;
import com.redhat.cloud.notifications.recipients.resolver.itservice.pojo.request.ITUserRequest;
import com.redhat.cloud.notifications.recipients.resolver.itservice.pojo.response.AccountRelationship;
import com.redhat.cloud.notifications.recipients.resolver.itservice.pojo.response.Email;
import com.redhat.cloud.notifications.recipients.resolver.itservice.pojo.response.ITUserResponse;
import com.redhat.cloud.notifications.recipients.resolver.itservice.pojo.response.Permission;
import com.redhat.cloud.notifications.recipients.resolver.mbop.MBOPService;
import com.redhat.cloud.notifications.recipients.resolver.mbop.MBOPUsers;
import com.redhat.cloud.notifications.recipients.resolver.mbop.MBOPUsers.MBOPUser;
import com.redhat.cloud.notifications.recipients.resolver.rbac.Page;
import com.redhat.cloud.notifications.recipients.resolver.rbac.RbacGroup;
import com.redhat.cloud.notifications.recipients.resolver.rbac.RbacServiceToService;
import com.redhat.cloud.notifications.recipients.resolver.rbac.RbacServiceToServiceOidc;
import com.redhat.cloud.notifications.recipients.resolver.rbac.RbacServiceToServicePsk;
import com.redhat.cloud.notifications.recipients.resolver.rbac.RbacUser;
import com.redhat.cloud.notifications.recipients.resolver.valkey.ValkeyUserCacheService;
import dev.failsafe.Failsafe;
import dev.failsafe.FailsafeException;
import dev.failsafe.RetryPolicy;
import dev.failsafe.function.CheckedSupplier;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import io.quarkus.cache.CacheResult;
import io.quarkus.logging.Log;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.resteasy.reactive.ClientWebApplicationException;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

import static java.lang.Boolean.TRUE;

@ApplicationScoped
public class FetchUsersFromExternalServices {

    public static final String COUNTER_REQUESTS = "notifications.recipients.resolver.requests";
    protected static final String COUNTER_TAG_FAILURES = "failures";
    protected static final String COUNTER_TAG_REQUEST_RESULT = "result";
    protected static final String COUNTER_TAG_SUCCESSES = "successes";
    protected static final String COUNTER_TAG_USER_PROVIDER = "user-provider";
    protected static final String COUNTER_TAG_USER_PROVIDER_RBAC = "rbac";
    protected static final String COUNTER_TAG_USER_PROVIDER_MBOP = "mbop";
    protected static final String COUNTER_TAG_USER_PROVIDER_IT = "it";

    public static final String ORG_ADMIN_PERMISSION = "admin:org:all";

    /**
     * Internal users (Red Hat employees) are only ever notified at their Red Hat address,
     * so any resolved user whose primary email is not under this domain is dropped.
     */
    public static final String REDHAT_EMAIL_DOMAIN = "@redhat.com";

    @Inject
    @RestClient
    RbacServiceToServicePsk rbacServiceToServicePsk;

    @Inject
    @RestClient
    RbacServiceToServiceOidc rbacServiceToServiceOidc;

    @Inject
    MeterRegistry meterRegistry;

    @Inject
    RecipientsResolverConfig recipientsResolverConfig;

    @Inject
    @RestClient
    MBOPService mbopService;

    @Inject
    @RestClient
    ITUserService itUserService;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    ValkeyUserCacheService valkeyUserCacheService;

    private RetryPolicy<Object> retryPolicy;

    private Map</* orgId */ String, AtomicInteger> rbacUsers = new ConcurrentHashMap<>();

    @PostConstruct
    public void postConstruct() {
        retryPolicy = RetryPolicy.builder()
                .onRetry(event -> this.incrementFailuresCounter())
                .handle(IOException.class)
                .withBackoff(recipientsResolverConfig.getInitialRetryBackoff(), recipientsResolverConfig.getMaxRetryBackoff())
                .withMaxAttempts(recipientsResolverConfig.getMaxRetryAttempts())
                .onRetriesExceeded(event -> {
                    // All retry attempts failed, let's log a warning about the failure.
                    Log.warn("Users fetching from external service failed", event.getException());
                })
                .build();
    }

    /**
     * Choose between PSK and OIDC RBAC clients based on feature flag
     */
    private RbacServiceToService getRbacClient(String orgId) {
        if (recipientsResolverConfig.isRbacOidcAuthEnabled(orgId)) {
            Log.debug("Using OIDC RBAC client");
            return rbacServiceToServiceOidc;
        } else {
            Log.debug("Using PSK RBAC client");
            return rbacServiceToServicePsk;
        }
    }

    @CacheResult(cacheName = "recipients-users-provider-get-users")
    public List<User> getUsers(String orgId, boolean adminsOnly) {
        Timer.Sample getUsersTotalTimer = Timer.start(meterRegistry);
        LocalDateTime globalStartTime = LocalDateTime.now();

        List<User> users;
        String supplier;

        try {
            if (recipientsResolverConfig.isFetchUsersWithRbacEnabled(orgId)) {
                Log.debug("Fetching users with RBAC");
                supplier = "RBAC";
                users = getWithPagination(
                    page -> retryOnError(() -> {
                        LocalDateTime startTime = LocalDateTime.now();
                        Page<RbacUser> rbacUserPage = getRbacClient(orgId).getUsers(orgId, adminsOnly, page * recipientsResolverConfig.getMaxResultsPerPage(), recipientsResolverConfig.getMaxResultsPerPage());
                        Duration duration = Duration.between(startTime, LocalDateTime.now());
                        if (recipientsResolverConfig.getLogTooLongRequestLimit().compareTo(duration) < 0) {
                            Log.warnf("Rbac service response time was %ds for request OrgId: %s, adminOnly: %s, page %d ", duration.toSeconds(), orgId, adminsOnly, page);
                        }

                        return rbacUserPage;
                    }));
            } else if (recipientsResolverConfig.isFetchUsersWithMbopEnabled(orgId)) {
                Log.debug("Fetching users with BOP/MBOP");
                supplier = "BOP";
                users = fetchUsersWithMbop(orgId, adminsOnly);
            } else {
                Log.debug("Fetching users with IT service");
                supplier = "IT";
                users = fetchUsersWithItUserService(orgId, adminsOnly);
            }
        } catch (final FailsafeException | WebApplicationException e) {
            // The counter needs to be incremented for the FailSafe exception
            // that gets thrown. The Failsafe retry operation will increment
            // the counter ${max_attempts} - 1 times, so, for example, if the
            // ${max_attempts} is 3:
            //
            // - The first time the operation fails no counter gets incremented.
            // - On the first retry, which is the second attempt, the counter
            //   will get incremented.
            // - On the second retry, which is the third attempt, the counter
            //   will get incremented.
            //
            // Therefore, for three attempts the counter gets incremented only
            // two times.
            this.incrementFailuresCounter();

            throw e;
        }

        if (Log.isDebugEnabled()) {
            Log.debugf("%d users found in external user directory", users.size());
            Log.debugf("[%s]", users.stream()
                .map(user -> String.format("{%s (%s) is admin: %b}", user.getUsername(), user.getId(), user.isAdmin()))
                .collect(Collectors.joining(", "))
            );
        }

        // Micrometer doesn't like when tags are null and throws a NPE.
        String orgIdTag = orgId == null ? "" : orgId;
        getUsersTotalTimer.stop(meterRegistry.timer("user-provider.get-users.total", "supplier", supplier));
        Duration duration = Duration.between(globalStartTime, LocalDateTime.now());
        Log.tracef("Supplier %s took %dms to fetch users of org %s", supplier, duration.toMillis(), orgIdTag);

        getRbacUsersGauge(orgIdTag).set(users.size());

        return users;
    }

    private List<User> fetchUsersWithItUserService(String orgId, boolean adminsOnly) {
        // Check Valkey L2 cache before calling IT service
        Optional<List<User>> cached = valkeyUserCacheService.getCachedUsers(orgId, adminsOnly);
        if (cached.isPresent()) {
            this.incrementSuccessesCounterWithTag(COUNTER_TAG_USER_PROVIDER_IT);
            return cached.get();
        }

        List<ITUserResponse> usersTotal = fetchItUsersPaged(
            firstResult -> new ITUserRequest(orgId, adminsOnly, firstResult, recipientsResolverConfig.getMaxResultsPerPage()));

        List<User> users = transformItUserToUser(usersTotal);

        // Store in Valkey L2 cache for cross-pod sharing
        valkeyUserCacheService.cacheUsers(orgId, adminsOnly, users);

        return users;
    }

    /**
     * Pages through the IT service {@code /v2/findUsers} endpoint, building one request per page via
     * {@code requestFactory} (which receives the first-result index) and accumulating every returned
     * {@link ITUserResponse}. Shared by the org-based and the internal-username-based lookups.
     */
    private List<ITUserResponse> fetchItUsersPaged(IntFunction<ITUserRequest> requestFactory) {
        List<ITUserResponse> usersPaging;
        List<ITUserResponse> usersTotal = new ArrayList<>();

        int firstResult = 0;

        do {
            if (firstResult > 0) {
                Log.infof("Fetching IT users page %d", (firstResult / recipientsResolverConfig.getMaxResultsPerPage()) + 1);
            }
            usersPaging = callItService(requestFactory.apply(firstResult));
            usersTotal.addAll(usersPaging);

            firstResult += recipientsResolverConfig.getMaxResultsPerPage();
        } while (usersPaging.size() == recipientsResolverConfig.getMaxResultsPerPage());

        return usersTotal;
    }

    /**
     * Performs a single IT {@code /v2/findUsers} call with retry, slow-request logging and the IT
     * success metric.
     */
    private List<ITUserResponse> callItService(ITUserRequest itRequest) {
        final LocalDateTime startTime = LocalDateTime.now();
        List<ITUserResponse> result = retryOnError(() -> itUserService.getUsers(itRequest));
        Duration duration = Duration.between(startTime, LocalDateTime.now());
        if (recipientsResolverConfig.getLogTooLongRequestLimit().compareTo(duration) < 0) {
            try {
                Log.warnf("It service response time was %ds for request %s", duration.toSeconds(), objectMapper.writeValueAsString(itRequest));
            } catch (JsonProcessingException e) {
                Log.error("unable to convert itRequest into Json string");
            }
        }
        this.incrementSuccessesCounterWithTag(COUNTER_TAG_USER_PROVIDER_IT);
        return result;
    }

    /**
     * Resolves internal users (Red Hat employees) by their internal username, with no org_id,
     * by calling the IT service with a {@code by.userPrincipals} request. The resolved users are
     * filtered to only keep Red Hat email addresses ({@value #REDHAT_EMAIL_DOMAIN}).
     *
     * @param userPrincipals the internal usernames to look up.
     * @return the resolved internal users that have a Red Hat email address.
     */
    @CacheResult(cacheName = "recipients-users-provider-get-internal-users")
    public List<User> getUsersByUserPrincipals(Set<String> userPrincipals) {
        if (userPrincipals == null || userPrincipals.isEmpty()) {
            return List.of();
        }

        // Split the principals into batches no larger than a page so we never re-send the whole principal
        // list on each request. Within a batch we still page by firstResultIndex (like the org lookup) so
        // a principal that maps to more than one IT user is not silently truncated.
        int pageSize = recipientsResolverConfig.getMaxResultsPerPage();
        List<String> principals = new ArrayList<>(userPrincipals);
        List<ITUserResponse> usersTotal = new ArrayList<>();
        for (int i = 0; i < principals.size(); i += pageSize) {
            List<String> batch = principals.subList(i, Math.min(i + pageSize, principals.size()));
            usersTotal.addAll(fetchItUsersPaged(firstResult -> ITUserRequest.forUserPrincipals(batch, firstResult, pageSize)));
        }

        List<User> users = transformItUserToUser(usersTotal);
        return filterInternalUsers(users);
    }

    /**
     * Keeps only the users that have a Red Hat email address. Any user without an email, or with
     * a non Red Hat email, is dropped and logged.
     */
    private List<User> filterInternalUsers(List<User> users) {
        List<User> redHatUsers = new ArrayList<>(users.size());
        for (User user : users) {
            if (user.getEmail() != null && user.getEmail().trim().toLowerCase().endsWith(REDHAT_EMAIL_DOMAIN)) {
                redHatUsers.add(user);
            } else {
                Log.infof("Skipping internal user %s because it does not have a Red Hat email address", user.getUsername());
            }
        }
        return redHatUsers;
    }

    private List<User> fetchUsersWithMbop(String orgId, boolean adminsOnly) {
        List<User> users;
        final List<MBOPUser> mbopUsers = new ArrayList<>();

        // Keep the offset to ask for more users in case we need it.
        int offset = 0;
        // The page size of the returned call. Used to see if we should
        // keep calling for more users!
        int pageSize;
        do {
            // Required variable since lambdas are not allowed to modify
            // the captured variables.
            int finalOffset = offset;
            final List<MBOPUser> receivedUsers = this.retryOnError(() -> {
                    LocalDateTime startTime = LocalDateTime.now();
                    try {
                        MBOPUsers receivedMbopUsers = mbopService.getUsersByOrgId(
                            recipientsResolverConfig.getMbopApiToken(),
                            recipientsResolverConfig.getMbopClientId(),
                            recipientsResolverConfig.getMbopEnv(),
                            orgId,
                            adminsOnly,
                            recipientsResolverConfig.getMaxResultsPerPage(),
                            finalOffset,
                            false,
                            "enabled",
                            true
                        );
                        List<MBOPUser> mbopUserlist = receivedMbopUsers.users();
                        Duration duration = Duration.between(startTime, LocalDateTime.now());
                        if (recipientsResolverConfig.getLogTooLongRequestLimit().compareTo(duration) < 0) {
                            Log.warnf("MBOP service response time was %ds for request OrgId: %s, adminOnly: %s, offset %d ", duration.toSeconds(), orgId, adminsOnly, finalOffset);
                        }
                        return mbopUserlist;
                    } catch (WebApplicationException ex) {
                        Log.errorf("Bop error with code: %s, body: %s", ex.getResponse().getStatus(), ex.getResponse().hasEntity() ? ex.getResponse().readEntity(Object.class) : "none");
                        throw ex;
                    }
                }
            );

            mbopUsers.addAll(receivedUsers);

            offset += receivedUsers.size();
            pageSize = receivedUsers.size();

            this.incrementSuccessesCounterWithTag(COUNTER_TAG_USER_PROVIDER_MBOP);
        } while (pageSize == recipientsResolverConfig.getMaxResultsPerPage());

        users = transformMBOPUserToUser(mbopUsers);
        return users;
    }

    List<User> transformItUserToUser(List<ITUserResponse> itUserResponses) {
        List<User> users = new ArrayList<>();
        for (ITUserResponse itUserResponse : itUserResponses) {
            // The username comes from the first authentication. Without it we cannot identify the user,
            // so skip the entry rather than letting an empty list crash the whole batch (a userPrincipals
            // lookup has no org filter and can return entries with no authentication/account relationship).
            if (itUserResponse.authentications == null || itUserResponse.authentications.isEmpty()) {
                Log.infof("Skipping IT user account id: %s because it has no authentications", itUserResponse.id);
                continue;
            }

            User user = new User();
            user.setId(itUserResponse.id);
            user.setUsername(itUserResponse.authentications.get(0).principal);

            if (itUserResponse.personalInformation != null) {
                user.setLocaleCode(itUserResponse.personalInformation.localeCode);
            }

            if (itUserResponse.accountRelationships == null || itUserResponse.accountRelationships.isEmpty()
                    || itUserResponse.accountRelationships.get(0).emails == null) {
                Log.infof("No email address found for user account id: %s with username: %s; keeping the user without an email", user.getId(), user.getUsername());
            } else {
                for (Email email : itUserResponse.accountRelationships.get(0).emails) {
                    if (email != null && email.isPrimary != null && email.isPrimary) {
                        user.setEmail(email.address);
                    }
                }
            }

            if (itUserResponse.accountRelationships != null) {
                for (AccountRelationship accountRelationship : itUserResponse.accountRelationships) {
                    if (accountRelationship.permissions != null) {
                        for (Permission permission : accountRelationship.permissions) {
                            if (ORG_ADMIN_PERMISSION.equals(permission.permissionCode)) {
                                user.setAdmin(true);
                            }
                        }
                    }
                }
            }

            users.add(user);
        }
        return users;
    }

    private AtomicInteger getRbacUsersGauge(String orgIdTag) {
        return rbacUsers.computeIfAbsent(orgIdTag, orgId -> {
            Set<Tag> tags = Set.of(Tag.of("orgId", orgId));
            return meterRegistry.gauge("user-provider.users", tags, new AtomicInteger());
        });
    }

    @CacheResult(cacheName = "recipients-users-provider-get-group-users")
    public List<User> getGroupUsers(String orgId, boolean adminOnly, UUID groupId) {
        Timer.Sample getGroupUsersTotalTimer = Timer.start(meterRegistry);
        RbacGroup rbacGroup;
        try {
            rbacGroup = retryOnError(() -> getRbacClient(orgId).getGroup(orgId, groupId));
        } catch (ClientWebApplicationException exception) {
            this.incrementFailuresCounterWithTag(COUNTER_TAG_USER_PROVIDER_RBAC);

            // The group does not exist (or no longer exists - ignore)
            if (exception.getResponse().getStatus() == Response.Status.NOT_FOUND.getStatusCode()) {
                return List.of();
            }

            throw exception;
        } catch (final FailsafeException e) {
            this.incrementFailuresCounterWithTag(COUNTER_TAG_USER_PROVIDER_RBAC);

            throw e;
        }

        List<User> users;
        if (rbacGroup.isPlatformDefault()) {
            users = getUsers(orgId, adminOnly);
        } else {
            users = getWithPagination(page -> {
                Timer.Sample getGroupUsersPageTimer = Timer.start(meterRegistry);
                Page<RbacUser> rbacUsers = retryOnError(() ->
                    getRbacClient(orgId).getGroupUsers(orgId, groupId, adminOnly, page * recipientsResolverConfig.getMaxResultsPerPage(), recipientsResolverConfig.getMaxResultsPerPage()));
                // Micrometer doesn't like when tags are null and throws a NPE.
                String orgIdTag = orgId == null ? "" : orgId;
                getGroupUsersPageTimer.stop(meterRegistry.timer("rbac.get-group-users.page", "orgId", orgIdTag));
                return rbacUsers;
            });
        }
        // Micrometer doesn't like when tags are null and throws a NPE.
        String orgIdTag = orgId == null ? "" : orgId;
        getGroupUsersTotalTimer.stop(meterRegistry.timer("rbac.get-group-users.total", "orgId", orgIdTag, "users", String.valueOf(users.size())));
        return users;
    }

    private <T> T retryOnError(final CheckedSupplier<T> usersServiceCall) {
        return Failsafe.with(retryPolicy).get(usersServiceCall);
    }

    private List<User> getWithPagination(Function<Integer, Page<RbacUser>> fetcher) {
        List<User> users = new ArrayList<>();
        int page = 0;
        Page<RbacUser> rbacUsers;
        do {
            rbacUsers = fetcher.apply(page++);
            for (RbacUser rbacUser : rbacUsers.getData()) {
                if (rbacUser.getActive()) {
                    User user = new User();
                    user.setUsername(rbacUser.getUsername());
                    user.setEmail(rbacUser.getEmail());
                    user.setAdmin(TRUE.equals(rbacUser.getOrgAdmin()));
                    users.add(user);
                }
            }

            this.incrementSuccessesCounterWithTag(COUNTER_TAG_USER_PROVIDER_RBAC);
        } while (rbacUsers.getData().size() == recipientsResolverConfig.getMaxResultsPerPage());
        return users;
    }

    List<User> transformMBOPUserToUser(final List<MBOPUser> mbopUsers) {
        final List<User> users = new ArrayList<>(mbopUsers.size());
        for (final MBOPUser mbopUser : mbopUsers) {
            final User user = new User();
            user.setId(mbopUser.id());
            user.setUsername(mbopUser.username());
            user.setEmail(mbopUser.email());
            users.add(user);
        }
        return users;
    }

    /**
     * Increments the requests counter.
     * @param requestResult the resulting state of the request.
     * @param userProvider the user provider to add to the counter's tag.
     */
    private void incrementCounter(final String requestResult, final String userProvider) {
        this.meterRegistry.counter(COUNTER_REQUESTS, Tags.of(COUNTER_TAG_REQUEST_RESULT, requestResult, COUNTER_TAG_USER_PROVIDER, userProvider)).increment();
    }

    /**
     * Increments the failures counter by adding the RBAC, MBOP or IT tags
     * depending on which user service is enabled. Useful for the retry policy
     * which is used with the three different user back ends.
     */
    private void incrementFailuresCounter() {
        if (this.recipientsResolverConfig.isFetchUsersWithRbacEnabled(null)) {
            this.incrementFailuresCounterWithTag(COUNTER_TAG_USER_PROVIDER_RBAC);
        } else if (this.recipientsResolverConfig.isFetchUsersWithMbopEnabled(null)) {
            this.incrementFailuresCounterWithTag(COUNTER_TAG_USER_PROVIDER_MBOP);
        } else {
            this.incrementFailuresCounterWithTag(COUNTER_TAG_USER_PROVIDER_IT);
        }
    }

    /**
     * Increments the "failed requests" count.
     * @param userProvider the user provider to add to the counter's tag.
     */
    private void incrementFailuresCounterWithTag(final String userProvider) {
        this.incrementCounter(COUNTER_TAG_FAILURES, userProvider);
    }

    /**
     * Increments the "succeeded requests" counter.
     * @param userProvider the user provider to add to the counter's tag.
     */
    private void incrementSuccessesCounterWithTag(final String userProvider) {
        this.incrementCounter(COUNTER_TAG_SUCCESSES, userProvider);
    }
}
