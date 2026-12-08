package com.redhat.cloud.notifications.processors.email;

import com.redhat.cloud.notifications.db.repositories.ApplicationRepository;
import com.redhat.cloud.notifications.db.repositories.BundleRepository;
import com.redhat.cloud.notifications.db.repositories.EndpointRepository;
import com.redhat.cloud.notifications.models.AggregatedDigest;
import com.redhat.cloud.notifications.models.AggregationCommand;
import com.redhat.cloud.notifications.models.Application;
import com.redhat.cloud.notifications.models.ApplicationAggregatedData;
import com.redhat.cloud.notifications.models.Bundle;
import com.redhat.cloud.notifications.models.Endpoint;
import com.redhat.cloud.notifications.models.SubscriptionType;
import com.redhat.cloud.notifications.recipients.User;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Builds the digests of ONE org and bundle: one {@link AggregatedDigest} per group of users that receive
 * identical data. It does not touch the database for writing, so a failure leaves nothing behind.
 * <p>
 * Differences with the engine on purpose: a failure while aggregating ANY application aborts the whole build (the engine
 * logs it and carries on with the other applications), so that the caller can fall back to the engine's own aggregation
 * for the complete bundle instead of sending a digest without that application's data.
 */
@ApplicationScoped
public class AggregatedDigestBuilder {

    /**
     * @param endpoint the email endpoint the digests are sent through (the first one, as the engine does)
     * @param digests  one digest per group of users that receive identical data
     */
    public record Digests(Endpoint endpoint, List<AggregatedDigest> digests) {
        static final Digests NONE = new Digests(null, List.of());
    }

    @Inject
    ApplicationRepository applicationRepository;

    @Inject
    BundleRepository bundleRepository;

    @Inject
    EndpointRepository endpointRepository;

    @Inject
    EmailAggregator emailAggregator;

    /**
     * @param aggregationCommands the commands of ONE org and bundle
     * @return the digests, or none when there is no email endpoint or nobody to send to
     * @throws RuntimeException if aggregating any of the applications fails
     */
    public Digests build(List<AggregationCommand> aggregationCommands) {
        final String orgId = aggregationCommands.getFirst().getOrgId();
        final String bundleName = aggregationCommands.getFirst().getAggregationKey().getBundle();
        final SubscriptionType subscriptionType = aggregationCommands.getFirst().getSubscriptionType();

        List<Endpoint> endpoints = findEndpoints(orgId, aggregationCommands);
        if (endpoints.isEmpty()) {
            Log.warnf("[org_id: %s] No email endpoints linked to the aggregated applications of bundle %s", orgId, bundleName);
            return Digests.NONE;
        }

        Bundle bundle = bundleRepository.getBundle(bundleName)
            .orElseThrow(() -> new IllegalArgumentException("Bundle not found: " + bundleName));

        Map<User, List<ApplicationAggregatedData>> userData = aggregateByApplication(aggregationCommands);
        Map<List<ApplicationAggregatedData>, Set<User>> usersWithSameData = groupUsersByAggregatedData(userData);

        Endpoint endpoint = endpoints.getFirst();
        List<AggregatedDigest> digests = new ArrayList<>();
        usersWithSameData.forEach((appDataList, users) -> {
            Set<String> recipients = users.stream().map(User::getUsername).collect(Collectors.toSet());
            digests.add(new AggregatedDigest(
                orgId,
                endpoint.getId(),
                subscriptionType,
                recipients,
                bundle.getName(),
                bundle.getDisplayName(),
                List.copyOf(appDataList)));
        });
        return new Digests(endpoint, digests);
    }

    /*
     * Same lookup as the engine: the email endpoints linked to the aggregated applications. The engine's endpoint
     * blacklist does not apply here: it protects connectors from slow customer integrations, not internal endpoints.
     */
    private List<Endpoint> findEndpoints(String orgId, List<AggregationCommand> aggregationCommands) {
        Set<UUID> applicationIds = aggregationCommands.stream()
            .map(command -> command.getAggregationKey().getApplicationId())
            .collect(Collectors.toSet());
        return new ArrayList<>(endpointRepository.getTargetEmailEndpointsForAggregation(orgId, applicationIds));
    }

    /*
     * Aggregates event data per application and collects results per user. Unlike the engine, a failing application
     * aborts everything: the error is logged with the context needed to fix it and rethrown.
     */
    private Map<User, List<ApplicationAggregatedData>> aggregateByApplication(List<AggregationCommand> aggregationCommands) {
        Map<User, List<ApplicationAggregatedData>> userData = new HashMap<>();

        for (AggregationCommand aggregationCommand : aggregationCommands) {
            Log.debugf("Processing aggregation command: %s", aggregationCommand);

            try {
                Application app = applicationRepository.getApplication(
                        aggregationCommand.getAggregationKey().getBundle(),
                        aggregationCommand.getAggregationKey().getApplication())
                    .orElseThrow(() -> new IllegalArgumentException(String.format(
                        "Application not found: %s/%s",
                        aggregationCommand.getAggregationKey().getBundle(),
                        aggregationCommand.getAggregationKey().getApplication())));

                Map<User, Map<String, Object>> aggregatedByUser = emailAggregator.getAggregated(
                    app.getId(), aggregationCommand.getAggregationKey(),
                    aggregationCommand.getSubscriptionType(), aggregationCommand.getStart(), aggregationCommand.getEnd());

                aggregatedByUser.forEach((user, data) ->
                    userData.computeIfAbsent(user, _ -> new ArrayList<>())
                        .add(new ApplicationAggregatedData(data, aggregationCommand.getAggregationKey().getApplication())));
            } catch (Exception ex) {
                Log.errorf(ex, "Error aggregating org %s, bundle %s, application %s",
                    aggregationCommand.getOrgId(),
                    aggregationCommand.getAggregationKey().getBundle(),
                    aggregationCommand.getAggregationKey().getApplication());
                throw new IllegalStateException("Aggregation failed for " + aggregationCommand.getAggregationKey(), ex);
            }
        }
        return userData;
    }

    /*
     * Groups users who have identical aggregated data so they can share a single digest.
     */
    private Map<List<ApplicationAggregatedData>, Set<User>> groupUsersByAggregatedData(
            Map<User, List<ApplicationAggregatedData>> userData) {
        Map<List<ApplicationAggregatedData>, Set<User>> grouped = userData.keySet().stream()
            .collect(Collectors.groupingBy(userData::get, Collectors.toSet()));
        Log.debugf("Grouped %d users into %d aggregated-data groups", userData.size(), grouped.size());
        return grouped;
    }
}
