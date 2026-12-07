package com.redhat.cloud.notifications.recipients.config;

import com.redhat.cloud.notifications.unleash.ToggleRegistry;
import com.redhat.cloud.notifications.unleash.UnleashContextBuilder;
import io.getunleash.Unleash;
import io.quarkus.logging.Log;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.Startup;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

@ApplicationScoped
public class RecipientsResolverConfig {

    /*
     * Env vars configuration
     */
    private static final String MAX_RESULTS_PER_PAGE = "notifications.recipients-resolver.max-results-per-page";
    private static final String RETRY_INITIAL_BACKOFF = "notifications.recipients-resolver.retry.initial-backoff";
    private static final String RETRY_MAX_ATTEMPTS = "notifications.recipients-resolver.retry.max-attempts";
    private static final String RETRY_MAX_BACKOFF = "notifications.recipients-resolver.retry.max-backoff";
    private static final String WARN_IF_DURATION_EXCEEDS = "notifications.recipients-resolver.warn-if-request-duration-exceeds";
    public static final String MBOP_APITOKEN = "notifications.recipients-resolver.mbop.api_token";
    public static final String MBOP_CLIENT_ID = "notifications.recipients-resolver.mbop.client_id";
    private static final String MBOP_ENV = "notifications.recipients-resolver.mbop.env";
    private static final String KESSEL_URL = "notifications.kessel.url";
    private static final String KESSEL_TIMEOUT_MS = "notifications.kessel.timeout-ms";
    private static final String CLOWDER_KESSEL_AUTHENTICATED = "clowder.optional-dependency-endpoints.kessel-inventory.api.authenticated";
    private static final String KESSEL_AUTHENTICATED = "notifications.kessel.authenticated";
    private static final String KESSEL_INSECURE_CLIENT_ENABLED = "notifications.kessel.insecure-client.enabled";
    private static final String KESSEL_CLIENT_ID = "notifications.kessel.authn.client-id";
    private static final String KESSEL_CLIENT_SECRET = "notifications.kessel.authn.client-secret";
    private static final String KESSEL_CLIENT_ISSUER = "notifications.kessel.authn.issuer";
    private static final String KESSEL_DOMAIN = "notifications.kessel.domain";
    private static final String IN_MEMORY_DB_ENABLED = "in-memory-db.enabled";
    private static final String VALKEY_USER_CACHE_TTL = "valkey-user-cache.ttl";
    private static final String VALKEY_MAX_MULTI_LENGTH = "valkey-user-cache.max-multi-length";

    /*
     * Unleash configuration
     */
    private String fetchUsersWithMbopToggle;
    private String fetchUsersWithRbacToggle;
    private String useKesselToggle;
    private String rbacOidcAuthToggle;
    private String fetchInternalUsersToggle;

    @ConfigProperty(name = MAX_RESULTS_PER_PAGE, defaultValue = "1000")
    int maxResultsPerPage;

    @ConfigProperty(name = RETRY_INITIAL_BACKOFF, defaultValue = "0.1S")
    Duration initialRetryBackoff;

    @ConfigProperty(name = RETRY_MAX_ATTEMPTS, defaultValue = "3")
    int maxRetryAttempts;

    @ConfigProperty(name = RETRY_MAX_BACKOFF, defaultValue = "1S")
    Duration maxRetryBackoff;

    @ConfigProperty(name = WARN_IF_DURATION_EXCEEDS, defaultValue = "30S")
    Duration logTooLongRequestLimit;

    @ConfigProperty(name = MBOP_APITOKEN, defaultValue = "na")
    String mbopApiToken;

    @ConfigProperty(name = MBOP_CLIENT_ID, defaultValue = "na")
    String mbopClientId;

    @ConfigProperty(name = MBOP_ENV, defaultValue = "na")
    String mbopEnv;

    @ConfigProperty(name = KESSEL_URL, defaultValue = "localhost:9081")
    String kesselUrl;

    @ConfigProperty(name = KESSEL_TIMEOUT_MS, defaultValue = "30000")
    long kesselTimeoutMs;

    @ConfigProperty(name = KESSEL_CLIENT_ID)
    Optional<String> kesselClientId;

    @ConfigProperty(name = KESSEL_CLIENT_SECRET)
    Optional<String> kesselClientSecret;

    @ConfigProperty(name = KESSEL_CLIENT_ISSUER)
    Optional<String> kesselClientIssuer;

    /**
     * Manual override of the Kessel client security mode. When set, it takes
     * precedence over both the Clowder V2 dependency endpoint flag and
     * {@link #kesselInsecureClientEnabled}.
     */
    @ConfigProperty(name = KESSEL_AUTHENTICATED)
    Optional<Boolean> kesselAuthenticated;

    /**
     * The {@code authenticated} flag of Kessel's Clowder V2 dependency endpoint,
     * when Clowder provides it. When set, it takes precedence over
     * {@link #kesselInsecureClientEnabled}.
     */
    Optional<Boolean> clowderKesselAuthenticated = Optional.empty();

    /**
     * Is the gRPC client supposed to skip OAuth2 authentication and TLS verification?
     */
    @ConfigProperty(name = KESSEL_INSECURE_CLIENT_ENABLED, defaultValue = "false")
    boolean kesselInsecureClientEnabled;

    @Inject
    ToggleRegistry toggleRegistry;

    @Inject
    Unleash unleash;

    // Keystore path for certificate expiry logging (supports both JKS and PKCS12)
    // StartupUtils auto-detects the format from the file extension (.jks, .p12, .pfx)
    @ConfigProperty(name = "notifications.it-services.keystore-path")
    Optional<String> itServicesKeystorePath;

    // SECURITY WARNING: This property contains sensitive credentials - never log this value
    @ConfigProperty(name = "notifications.it-services.keystore-password")
    Optional<String> itServicesKeystorePassword;

    @ConfigProperty(name = KESSEL_DOMAIN, defaultValue = "redhat")
    String kesselDomain;

    @ConfigProperty(name = IN_MEMORY_DB_ENABLED, defaultValue = "false")
    boolean inMemoryDbEnabled;

    @ConfigProperty(name = VALKEY_USER_CACHE_TTL, defaultValue = "PT10M")
    Duration valkeyUserCacheTtl;

    /**
     * Maximum length, in bytes, of a single Valkey bulk reply (e.g. the serialized user list
     * returned by a GET). The Vert.x Redis parser rejects replies larger than this. The client
     * default is 64 KB (65535), which is too small for orgs with thousands of cached users, so it
     * is raised to 2 MB here. Must stay below {@link Integer#MAX_VALUE} (~2 GB).
     *
     * <p>This value is also used as the write-side ceiling: payloads larger than this are not
     * cached (see {@code ValkeyUserCacheService.cacheUsers}), since writing a blob that cannot be
     * read back would only trigger the {@code ILLEGAL_STATE Redis Multi length ... exceeds the
     * configured maxMultiLength} error on the next GET. Keeping the ceiling moderate also bounds
     * the heap, network bandwidth and latency cost of each cache entry.
     */
    @ConfigProperty(name = VALKEY_MAX_MULTI_LENGTH, defaultValue = "2097152")
    int valkeyMaxMultiLength;

    @PostConstruct
    void postConstruct() {
        clowderKesselAuthenticated = readClowderKesselAuthenticated(ConfigProvider.getConfig());
        fetchUsersWithMbopToggle = toggleRegistry.register("fetch-users-with-mbop", true);
        fetchUsersWithRbacToggle = toggleRegistry.register("fetch-users-with-rbac", true);
        useKesselToggle = toggleRegistry.register("use-kessel", true);
        rbacOidcAuthToggle = toggleRegistry.register("rbac-oidc-auth", true);
        fetchInternalUsersToggle = toggleRegistry.register("fetch-internal-users", true);
    }

    void logConfigAtStartup(@Observes Startup event) {

        Map<String, Object> config = new TreeMap<>();
        config.put(fetchUsersWithMbopToggle, isFetchUsersWithMbopEnabled(null));
        config.put(fetchUsersWithRbacToggle, isFetchUsersWithRbacEnabled(null));
        config.put(MAX_RESULTS_PER_PAGE, getMaxResultsPerPage());
        config.put(MBOP_ENV, getMbopEnv());
        config.put(RETRY_INITIAL_BACKOFF, getInitialRetryBackoff());
        config.put(RETRY_MAX_ATTEMPTS, getMaxRetryAttempts());
        config.put(RETRY_MAX_BACKOFF, getMaxRetryBackoff());
        config.put(WARN_IF_DURATION_EXCEEDS, getLogTooLongRequestLimit());
        config.put(useKesselToggle, isUseKesselEnabled(null));
        config.put(rbacOidcAuthToggle, isRbacOidcAuthEnabled(null));
        config.put(fetchInternalUsersToggle, isFetchInternalUsersEnabled(null));
        config.put(KESSEL_URL, getKesselUrl());
        config.put(KESSEL_TIMEOUT_MS, getKesselTimeoutMs());
        config.put(CLOWDER_KESSEL_AUTHENTICATED, clowderKesselAuthenticated.map(String::valueOf).orElse("<not set>"));
        config.put(KESSEL_AUTHENTICATED, kesselAuthenticated.map(String::valueOf).orElse("<not set>"));
        config.put(KESSEL_INSECURE_CLIENT_ENABLED, isKesselInsecureClientEnabled());
        config.put(KESSEL_DOMAIN, getKesselDomain());
        config.put(IN_MEMORY_DB_ENABLED, isInMemoryDbEnabled());
        config.put(VALKEY_USER_CACHE_TTL, getValkeyUserCacheTtl());
        config.put(VALKEY_MAX_MULTI_LENGTH, getValkeyMaxMultiLength());

        Log.info("=== Startup configuration ===");
        config.forEach((key, value) -> {
            Log.infof("%s=%s", key, value);
        });
    }

    public boolean isFetchUsersWithMbopEnabled(String orgId) {
        return unleash.isEnabled(fetchUsersWithMbopToggle, UnleashContextBuilder.buildUnleashContextWithOrgId(orgId), false);
    }

    public boolean isFetchUsersWithRbacEnabled(String orgId) {
        return unleash.isEnabled(fetchUsersWithRbacToggle, UnleashContextBuilder.buildUnleashContextWithOrgId(orgId), false);
    }

    public boolean isUseKesselEnabled(String orgId) {
        return unleash.isEnabled(useKesselToggle, UnleashContextBuilder.buildUnleashContextWithOrgId(orgId), false);
    }

    public boolean isRbacOidcAuthEnabled(String orgId) {
        return unleash.isEnabled(rbacOidcAuthToggle, UnleashContextBuilder.buildUnleashContextWithOrgId(orgId), false);
    }

    public boolean isFetchInternalUsersEnabled(String orgId) {
        return unleash.isEnabled(fetchInternalUsersToggle, UnleashContextBuilder.buildUnleashContextWithOrgId(orgId), false);
    }

    public int getMaxResultsPerPage() {
        return maxResultsPerPage;
    }

    public int getMaxRetryAttempts() {
        return maxRetryAttempts;
    }

    public Duration getInitialRetryBackoff() {
        return initialRetryBackoff;
    }

    public Duration getMaxRetryBackoff() {
        return maxRetryBackoff;
    }

    public String getMbopApiToken() {
        return mbopApiToken;
    }

    public String getMbopClientId() {
        return mbopClientId;
    }

    public String getMbopEnv() {
        return mbopEnv;
    }

    public boolean isKesselInsecureClientEnabled() {
        return kesselAuthenticated
            .or(() -> clowderKesselAuthenticated)
            .map(authenticated -> !authenticated)
            .orElse(kesselInsecureClientEnabled);
    }

    /**
     * Reads the {@code authenticated} flag of Kessel's Clowder V2 dependency
     * endpoint. The lookup is done here instead of through a property
     * expression because clowder-quarkus-config-source throws when the V2
     * entry has a {@code uri} but no {@code authenticated} flag, which older
     * Clowder versions emit. A property expression would then prevent the
     * application from starting.
     * @param config the configuration to read the flag from.
     * @return the flag, or an empty optional when it is absent or unreadable.
     */
    static Optional<Boolean> readClowderKesselAuthenticated(final Config config) {
        try {
            return config.getOptionalValue(CLOWDER_KESSEL_AUTHENTICATED, Boolean.class);
        } catch (final IllegalStateException e) {
            Log.warnf("Ignoring the Clowder V2 dependency endpoint flag for Kessel: %s", e.getMessage());
            return Optional.empty();
        }
    }

    public String getKesselUrl() {
        return kesselUrl;
    }

    public long getKesselTimeoutMs() {
        return kesselTimeoutMs;
    }

    public Duration getLogTooLongRequestLimit() {
        return logTooLongRequestLimit;
    }

    public Optional<String> getItServicesKeystorePath() {
        return itServicesKeystorePath;
    }

    public Optional<String> getItServicesKeystorePassword() {
        return itServicesKeystorePassword;
    }

    public Optional<String> getKesselClientId() {
        return kesselClientId;
    }

    public Optional<String> getKesselClientSecret() {
        return kesselClientSecret;
    }

    public Optional<String> getKesselClientIssuer() {
        return kesselClientIssuer;
    }

    public String getKesselDomain() {
        return kesselDomain;
    }

    public boolean isInMemoryDbEnabled() {
        return inMemoryDbEnabled;
    }

    public Duration getValkeyUserCacheTtl() {
        return valkeyUserCacheTtl;
    }

    public int getValkeyMaxMultiLength() {
        return valkeyMaxMultiLength;
    }
}
