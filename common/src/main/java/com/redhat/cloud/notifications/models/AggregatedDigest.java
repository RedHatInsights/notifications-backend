package com.redhat.cloud.notifications.models;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The digest of ONE group of recipients: the users who receive identical data. The aggregator stores one of these
 * per group in a {@code payload_details} row; the entries of the aggregation trigger (see
 * {@link AggregatedPayloadEntry}) point at the stored rows. The digest is connector-neutral: the email-specific
 * parts of the final notification are added by the engine and the email connector.
 *
 * @param orgId             the organization the digest belongs to
 * @param endpointId        the endpoint the digest is sent through
 * @param subscriptionType  the subscription type of the digest (DAILY or WEEKLY)
 * @param recipients        the usernames of the group
 * @param bundleName        the name of the bundle the digest belongs to
 * @param bundleDisplayName the display name of the bundle
 * @param applications      the aggregated data of each application
 */
public record AggregatedDigest(
    @JsonProperty("org_id") String orgId,
    @JsonProperty("endpoint_id") UUID endpointId,
    @JsonProperty("subscription_type") SubscriptionType subscriptionType,
    @JsonProperty("recipients") Set<String> recipients,
    @JsonProperty("bundle_name") String bundleName,
    @JsonProperty("bundle_display_name") String bundleDisplayName,
    @JsonProperty("applications") List<ApplicationAggregatedData> applications
) {

    /**
     * Key of the message property that marks a {@code payload_details} reference as aggregated content: the engine
     * adds it next to {@code payload_details_id} when it routes aggregated content, and the connector uses it to
     * tell aggregated content apart from a stored full notification payload.
     */
    public static final String AGGREGATED_CONTENT_MARKER_KEY = "aggregated_content";

    public AggregatedDigest {
        Objects.requireNonNull(orgId, "org_id is mandatory");
        Objects.requireNonNull(endpointId, "endpoint_id is mandatory");
        Objects.requireNonNull(subscriptionType, "subscription_type is mandatory");
        Objects.requireNonNull(recipients, "recipients is mandatory");
        Objects.requireNonNull(bundleName, "bundle_name is mandatory");
        Objects.requireNonNull(bundleDisplayName, "bundle_display_name is mandatory");
        Objects.requireNonNull(applications, "applications is mandatory");
    }
}
