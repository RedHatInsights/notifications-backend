package com.redhat.cloud.notifications.db.repositories;

import com.redhat.cloud.notifications.TestHelpers;
import com.redhat.cloud.notifications.db.Query;
import com.redhat.cloud.notifications.db.ResourceHelpers;
import com.redhat.cloud.notifications.db.Sort;
import com.redhat.cloud.notifications.models.CompositeEndpointType;
import com.redhat.cloud.notifications.models.Endpoint;
import com.redhat.cloud.notifications.models.EndpointType;
import com.redhat.cloud.notifications.models.HttpType;
import com.redhat.cloud.notifications.models.SystemSubscriptionProperties;
import com.redhat.cloud.notifications.models.WebhookProperties;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.redhat.cloud.notifications.TestConstants.DEFAULT_ACCOUNT_ID;
import static com.redhat.cloud.notifications.TestConstants.DEFAULT_ORG_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;

@QuarkusTest
public class EndpointRepositoryTest {

    private static final String NOT_USED = "not-used";

    @Inject
    ResourceHelpers resourceHelpers;

    @Inject
    EndpointRepository endpointRepository;

    @Test
    void shouldSortCorrectly() {
        String orgId = "endpoint-repository-test-sort";

        List<Endpoint> createdEndpointList = Stream.of(
            resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.CAMEL, NOT_USED, "1", NOT_USED, null, true),
            resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.WEBHOOK, null, "2", NOT_USED, null, true),
            resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.EMAIL_SUBSCRIPTION, null, "3", NOT_USED, null, true),
            resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.CAMEL, NOT_USED, "4", NOT_USED, null, false),
            resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.CAMEL, NOT_USED, "5", NOT_USED, null, false),
            resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.CAMEL, NOT_USED, "6", NOT_USED, null, false),
            resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.DRAWER, null, "7", NOT_USED, null, true),
            resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.PAGERDUTY, null, "8", NOT_USED, null, true)
        )
                // In java 17 - my system retrieves a created field (LocalDateTime) with higher precision of what's really stored - load the data for the sake of the test.
                .map(endpoint -> endpointRepository.getEndpoint(endpoint.getOrgId(), endpoint.getId())).toList();

        Set<CompositeEndpointType> compositeEndpointTypes = Set.of(
                CompositeEndpointType.fromString("camel"),
                CompositeEndpointType.fromString("webhook"),
                CompositeEndpointType.fromString("email_subscription"),
                CompositeEndpointType.fromString("drawer"),
                CompositeEndpointType.fromString("pagerduty")
        );

        Function<Query, List<Endpoint>> provider = query -> endpointRepository.getEndpointsPerCompositeType(orgId, null, compositeEndpointTypes, null, query, false);
        TestHelpers.testSorting(
                "id",
                provider,
                endpoints -> endpoints.stream().map(Endpoint::getId).collect(Collectors.toList()),
                Sort.Order.ASC,
                createdEndpointList.stream().map(Endpoint::getId).map(UUID::toString).sorted().map(UUID::fromString).collect(Collectors.toList())
        );

        TestHelpers.testSorting(
                "name",
                provider,
                endpoints -> endpoints.stream().map(Endpoint::getName).collect(Collectors.toList()),
                Sort.Order.ASC,
                createdEndpointList.stream().map(Endpoint::getName).sorted().collect(Collectors.toList())
        );

        TestHelpers.testSorting(
                "enabled",
                provider,
                endpoints -> endpoints.stream().map(Endpoint::isEnabled).collect(Collectors.toList()),
                Sort.Order.ASC,
                List.of(Boolean.FALSE, Boolean.FALSE, Boolean.FALSE, Boolean.TRUE, Boolean.TRUE, Boolean.TRUE, Boolean.TRUE, Boolean.TRUE)
        );

        TestHelpers.testSorting(
                "type",
                provider,
                endpoints -> endpoints.stream().map(Endpoint::getType).collect(Collectors.toList()),
                Sort.Order.ASC,
                List.of(EndpointType.CAMEL, EndpointType.CAMEL, EndpointType.CAMEL, EndpointType.CAMEL, EndpointType.DRAWER, EndpointType.EMAIL_SUBSCRIPTION, EndpointType.PAGERDUTY, EndpointType.WEBHOOK)
        );

        TestHelpers.testSorting(
                "created",
                provider,
                endpoints -> endpoints.stream().map(Endpoint::getCreated).collect(Collectors.toList()),
                Sort.Order.ASC,
                createdEndpointList.stream().map(Endpoint::getCreated).sorted().collect(Collectors.toList())
        );
    }

    @Test
    void queryBuilderTest() {

        TypedQuery<Endpoint> query = endpointRepository.buildEndpointQuery(
            null,
            null,
            Set.of(
                new CompositeEndpointType(EndpointType.WEBHOOK),
                new CompositeEndpointType(EndpointType.CAMEL, "splunk")
            ),
            null,
            null,
            Optional.empty(),
            false
        );
        org.hibernate.query.Query<Endpoint> hibernateQuery = query.unwrap(org.hibernate.query.Query.class);
        String queryString = hibernateQuery.getQueryString();
        assertEquals("SELECT e FROM Endpoint e WHERE e.orgId IS NULL AND (e.compositeType.type IN (:endpointType) OR e.compositeType IN (:compositeTypes))", queryString);
        assertEquals(2, hibernateQuery.getParameters().size());

        // without sub-types
        query = endpointRepository.buildEndpointQuery(
            null,
            null,
            Set.of(
                new CompositeEndpointType(EndpointType.WEBHOOK)
            ),
            null,
            null,
            Optional.empty(),
            false
        );
        hibernateQuery = query.unwrap(org.hibernate.query.Query.class);
        queryString = hibernateQuery.getQueryString();
        assertEquals("SELECT e FROM Endpoint e WHERE e.orgId IS NULL AND (e.compositeType.type IN (:endpointType))", queryString);
        assertEquals(1, hibernateQuery.getParameters().size());

        // with sub-types
        query = endpointRepository.buildEndpointQuery(
            null,
            null,
            Set.of(
                new CompositeEndpointType(EndpointType.CAMEL, "splunk")
            ),
            null,
            null,
            Optional.empty(),
            false
        );
        hibernateQuery = query.unwrap(org.hibernate.query.Query.class);
        queryString = hibernateQuery.getQueryString();
        assertEquals("SELECT e FROM Endpoint e WHERE e.orgId IS NULL AND (e.compositeType IN (:compositeTypes))", queryString);
        assertEquals(1, hibernateQuery.getParameters().size());
    }

    /**
     * Tests that an endpoint is successfully found in the database with the
     * function under test.
     */
    @Test
    void endpointExistsByUuidAndOrgId() {
        final String orgId = "endpoint-exists-by-uuid-and-org-id";
        final Endpoint createdEndpoint = this.resourceHelpers.createEndpoint("account-id", orgId, EndpointType.CAMEL);

        Assertions.assertTrue(this.endpointRepository.existsByUuidAndOrgId(createdEndpoint.getId(), orgId), "the just created endpoint wasn't found by the exists by UUID and OrgId query");
    }

    /**
     * Tests that the function under test will return "false" if an endpoint
     * is not found by its UUID and OrgId.
     */
    @Test
    void endpointDoesntExistByUuidAndOrgId() {
        Assertions.assertFalse(this.endpointRepository.existsByUuidAndOrgId(UUID.randomUUID(), "random-org-id"), "an endpoint was found by its UUID in the database, though it wasn't expected");
    }

    /**
     * Tests that the function under test will return "false" if an existing
     * UUID is provided but with a different org id.
     */
    @Test
    void endpointDoesntExistByUuidAndIncorrectOrgId() {
        final String orgId = "endpoint-exists-by-uuid-and-incorrect-org-id";
        final Endpoint createdEndpoint = this.resourceHelpers.createEndpoint("account-id", orgId, EndpointType.CAMEL);

        Assertions.assertFalse(this.endpointRepository.existsByUuidAndOrgId(createdEndpoint.getId(), "incorrect-org-id"));
    }


    /**
     * Tests that the {@link EndpointRepository#getNonSystemEndpointsByOrgIdWithLimitAndOffset(Optional, int, int)}
     * function only fetches regular endpoints, and that it respects the
     * "limit" and "offset" values.
     */
    @Test
    void testGetNonSystemEndpointsWithLimitAndOffset() {
        resourceHelpers.deleteEndpoints();
        // Create a few regular and migratable endpoints.
        final int regularEndpointsToCreate = 10;
        final ArrayList<Endpoint> createdEndpoints = new ArrayList<>(regularEndpointsToCreate);
        final Random random = new Random();
        for (int i = 0; i < regularEndpointsToCreate; i++) {
            final WebhookProperties webhookProperties = new WebhookProperties();
            webhookProperties.setDisableSslVerification(false);
            webhookProperties.setMethod(HttpType.GET);
            webhookProperties.setUrl("https://redhat.com");

            final Endpoint createdEndpoint = this.resourceHelpers.createEndpoint(
                DEFAULT_ACCOUNT_ID,
                DEFAULT_ORG_ID,
                EndpointType.WEBHOOK,
                null,
                String.format("Webhook integration %s", i),
                String.format("Webhook integration %s", i),
                webhookProperties,
                true,
                LocalDateTime.now(ZoneOffset.UTC).minusDays(i)
            );

            createdEndpoints.add(createdEndpoint);
        }

        // Create some integrations in a different organization.
        for (int i = 0; i < regularEndpointsToCreate; i++) {
            final WebhookProperties webhookProperties = new WebhookProperties();
            webhookProperties.setDisableSslVerification(false);
            webhookProperties.setMethod(HttpType.GET);
            webhookProperties.setUrl("https://redhat.com");

            final Endpoint createdEndpoint = this.resourceHelpers.createEndpoint(
                DEFAULT_ACCOUNT_ID + "other",
                DEFAULT_ORG_ID + "other",
                EndpointType.WEBHOOK,
                null,
                String.format("Webhook integration %s", i),
                String.format("Webhook integration %s", i),
                webhookProperties,
                true,
                LocalDateTime.now(ZoneOffset.UTC).minusDays(i)
            );

            createdEndpoints.add(createdEndpoint);
        }

        // Create a few system endpoints.
        for (int i = 0; i < 5; i++) {
            final SystemSubscriptionProperties properties = new SystemSubscriptionProperties();
            properties.setOnlyAdmins(random.nextBoolean());

            this.resourceHelpers.createEndpoint(
                null,
                null,
                EndpointType.EMAIL_SUBSCRIPTION,
                null,
                "Email endpoint",
                "System email endpoint",
                properties,
                true,
                LocalDateTime.now()
            );
        }

        // Call the function under test.
        final List<Endpoint> fetchedEndpoints = this.endpointRepository.getNonSystemEndpointsByOrgIdWithLimitAndOffset(Optional.of(DEFAULT_ORG_ID), 50, 0);
        Assertions.assertEquals(regularEndpointsToCreate, fetchedEndpoints.size(), "unexpected number of endpoints fetched");

        // Make sure all the endpoints are non system endpoints.
        fetchedEndpoints.forEach(
            endpoint -> Assertions.assertFalse(
                EndpointType.DRAWER.equals(endpoint.getType()) || EndpointType.EMAIL_SUBSCRIPTION.equals(endpoint.getType()),
                "fetched a system endpoint type when the function under test should not have fetched any"
            )
        );

        // Call the function under test with a limit.
        final List<Endpoint> limitedEndpoints = this.endpointRepository.getNonSystemEndpointsByOrgIdWithLimitAndOffset(Optional.of(DEFAULT_ORG_ID), 1, 0);
        Assertions.assertEquals(1, limitedEndpoints.size(), "only one endpoint should have been fetched. The limit option has not been respected");

        // Call the function under test with an offset. Reverse the created
        // endpoints so that the "oldest" one goes first in the list.+
        final List<Endpoint> reversedEndpoints = createdEndpoints.reversed();
        final Iterator<Endpoint> expectedEndpoints = reversedEndpoints.iterator();
        for (int i = 0; i < regularEndpointsToCreate; i++) {
            final List<Endpoint> offsetedEndpoint = this.endpointRepository.getNonSystemEndpointsByOrgIdWithLimitAndOffset(Optional.of(DEFAULT_ORG_ID), 1, i);
            Assertions.assertEquals(1, offsetedEndpoint.size(), "only a single endpoint should hav been fetched since the limit is set to \"1\"");

            // Compare the fetched endpoint from the database with the one we
            // expect. ChronoUnit is used because the nanoseconds get trimmed
            // when getting stored in the database, so technically both
            // instants are not the same, but we know they are.
            final Endpoint expectedEndpoint = expectedEndpoints.next();
            Assertions.assertEquals(0, ChronoUnit.DAYS.between(expectedEndpoint.getCreated(), offsetedEndpoint.getFirst().getCreated()), String.format("the function under test should have fetched an endpoint created \"%s\" days ago", i));
        }

        // When applied the offset "0", we should get the oldest integration by
        // default due to the "order by" clause.
        final List<Endpoint> oldestEndpoint = this.endpointRepository.getNonSystemEndpointsByOrgIdWithLimitAndOffset(Optional.of(DEFAULT_ORG_ID), 1, 0);
        Assertions.assertEquals(0, ChronoUnit.DAYS.between(reversedEndpoints.getFirst().getCreated(), oldestEndpoint.getFirst().getCreated()), "when the offset is \"0\", the oldest endpoint should have been fetched from the database");

        // When applied the highest offset, the newest endpoint should have
        // been fetched due to the "order by" clause.
        final List<Endpoint> newestEndpoint = this.endpointRepository.getNonSystemEndpointsByOrgIdWithLimitAndOffset(Optional.of(DEFAULT_ORG_ID), 1, regularEndpointsToCreate - 1);
        Assertions.assertEquals(0, ChronoUnit.DAYS.between(reversedEndpoints.getLast().getCreated(), newestEndpoint.getFirst().getCreated()), "when the offset is the highest one, the newest endpoint should have been fetched from the database");
    }

    @Test
    void resolveNextSystemSubscriptionEndpointNameNoExistingEndpoints() {
        String orgId = "resolve-name-" + UUID.randomUUID();

        assertEquals("Email integration",
            endpointRepository.resolveNextSystemSubscriptionEndpointName(orgId, EndpointType.EMAIL_SUBSCRIPTION));
        assertEquals("Drawer integration",
            endpointRepository.resolveNextSystemSubscriptionEndpointName(orgId, EndpointType.DRAWER));
    }

    @Test
    void resolveNextSystemSubscriptionEndpointNameSequentialSuffix() {
        String orgId = "resolve-name-" + UUID.randomUUID();

        resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.EMAIL_SUBSCRIPTION,
            null, "Email integration", "desc", new SystemSubscriptionProperties(), true);
        assertEquals("Email integration 1",
            endpointRepository.resolveNextSystemSubscriptionEndpointName(orgId, EndpointType.EMAIL_SUBSCRIPTION));

        resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.EMAIL_SUBSCRIPTION,
            null, "Email integration 1", "desc", new SystemSubscriptionProperties(), true);
        assertEquals("Email integration 2",
            endpointRepository.resolveNextSystemSubscriptionEndpointName(orgId, EndpointType.EMAIL_SUBSCRIPTION));
    }

    @Test
    void resolveNextSystemSubscriptionEndpointNameFillsGap() {
        String orgId = "resolve-name-" + UUID.randomUUID();

        resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.EMAIL_SUBSCRIPTION,
            null, "Email integration", "desc", new SystemSubscriptionProperties(), true);
        resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.EMAIL_SUBSCRIPTION,
            null, "Email integration 2", "desc", new SystemSubscriptionProperties(), true);
        assertEquals("Email integration 1",
            endpointRepository.resolveNextSystemSubscriptionEndpointName(orgId, EndpointType.EMAIL_SUBSCRIPTION));
    }

    @Test
    void resolveNextSystemSubscriptionEndpointNameFromList() {
        Endpoint ep1 = new Endpoint();
        ep1.setName("Email integration");
        Endpoint ep2 = new Endpoint();
        ep2.setName("Email integration 1");

        assertEquals("Email integration 2",
            endpointRepository.resolveNextSystemSubscriptionEndpointName(List.of(ep1, ep2), EndpointType.EMAIL_SUBSCRIPTION));
        assertEquals("Email integration",
            endpointRepository.resolveNextSystemSubscriptionEndpointName(List.of(), EndpointType.EMAIL_SUBSCRIPTION));
        assertEquals("Drawer integration",
            endpointRepository.resolveNextSystemSubscriptionEndpointName(List.of(), EndpointType.DRAWER));
    }

    @Test
    void getSystemSubscriptionEndpointsReturnsPropertiesLoaded() {
        String orgId = "get-sys-ep-" + UUID.randomUUID().toString().substring(0, 8);
        SystemSubscriptionProperties props = new SystemSubscriptionProperties();
        props.setOnlyAdmins(true);

        endpointRepository.createSystemSubscriptionEndpoint(DEFAULT_ACCOUNT_ID, orgId, props, EndpointType.EMAIL_SUBSCRIPTION, "Email integration");

        List<Endpoint> endpoints = endpointRepository.getSystemSubscriptionEndpoints(orgId, EndpointType.EMAIL_SUBSCRIPTION);
        assertEquals(1, endpoints.size());
        Assertions.assertNotNull(endpoints.getFirst().getProperties(SystemSubscriptionProperties.class));
        Assertions.assertTrue(endpoints.getFirst().getProperties(SystemSubscriptionProperties.class).isOnlyAdmins());
    }

    @Test
    void updateEndpointDerivesGroupIdFromGroupIdsWhenGroupIdMissing() {
        String orgId = "update-ep-" + UUID.randomUUID().toString().substring(0, 8);

        Endpoint endpoint = resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.EMAIL_SUBSCRIPTION,
            null, "Email integration", "desc", new SystemSubscriptionProperties(), true);

        // Multiple target groups without an explicit legacy groupId.
        Set<UUID> groupIds = Set.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        SystemSubscriptionProperties updatedProps = new SystemSubscriptionProperties();
        updatedProps.setOnlyAdmins(true);
        updatedProps.setGroupId(null);
        updatedProps.setGroupIds(groupIds);
        endpoint.setProperties(updatedProps);

        assertEquals(true, endpointRepository.updateEndpoint(endpoint));

        SystemSubscriptionProperties stored = endpointRepository.getEndpoint(orgId, endpoint.getId())
            .getProperties(SystemSubscriptionProperties.class);
        // The legacy groupId is back-filled with the lowest of the targeted groupIds.
        assertEquals(Collections.min(groupIds), stored.getGroupId());
        assertEquals(groupIds, stored.getGroupIds());
    }

    @Test
    void updateEndpointKeepsExplicitGroupIdOverGroupIds() {
        String orgId = "update-ep-" + UUID.randomUUID().toString().substring(0, 8);

        Endpoint endpoint = resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.DRAWER,
            null, "Drawer integration", "desc", new SystemSubscriptionProperties(), true);

        UUID explicitGroupId = UUID.randomUUID();
        Set<UUID> groupIds = Set.of(UUID.randomUUID(), UUID.randomUUID());
        SystemSubscriptionProperties updatedProps = new SystemSubscriptionProperties();
        updatedProps.setGroupId(explicitGroupId);
        updatedProps.setGroupIds(groupIds);
        endpoint.setProperties(updatedProps);

        assertEquals(true, endpointRepository.updateEndpoint(endpoint));

        SystemSubscriptionProperties stored = endpointRepository.getEndpoint(orgId, endpoint.getId())
            .getProperties(SystemSubscriptionProperties.class);
        // An explicit groupId must not be overwritten by the groupIds minimum.
        assertEquals(explicitGroupId, stored.getGroupId());
        assertEquals(groupIds, stored.getGroupIds());
    }

    @Test
    void updateEndpointLeavesGroupIdNullWhenNoGroupsProvided() {
        String orgId = "update-ep-" + UUID.randomUUID().toString().substring(0, 8);

        SystemSubscriptionProperties initialProps = new SystemSubscriptionProperties();
        initialProps.setGroupId(UUID.randomUUID());
        Endpoint endpoint = resourceHelpers.createEndpoint(DEFAULT_ACCOUNT_ID, orgId, EndpointType.EMAIL_SUBSCRIPTION,
            null, "Email integration", "desc", initialProps, true);

        // Neither a legacy groupId nor any groupIds are provided on update.
        SystemSubscriptionProperties updatedProps = new SystemSubscriptionProperties();
        updatedProps.setGroupId(null);
        updatedProps.setGroupIds(null);
        endpoint.setProperties(updatedProps);

        assertEquals(true, endpointRepository.updateEndpoint(endpoint));

        SystemSubscriptionProperties stored = endpointRepository.getEndpoint(orgId, endpoint.getId())
            .getProperties(SystemSubscriptionProperties.class);
        Assertions.assertNull(stored.getGroupId());
        Assertions.assertTrue(stored.getGroupIds() == null || stored.getGroupIds().isEmpty());
    }
}
