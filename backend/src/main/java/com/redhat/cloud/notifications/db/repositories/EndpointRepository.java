package com.redhat.cloud.notifications.db.repositories;

import com.redhat.cloud.notifications.db.Query;
import com.redhat.cloud.notifications.db.Sort;
import com.redhat.cloud.notifications.models.CamelProperties;
import com.redhat.cloud.notifications.models.CompositeEndpointType;
import com.redhat.cloud.notifications.models.Endpoint;
import com.redhat.cloud.notifications.models.EndpointProperties;
import com.redhat.cloud.notifications.models.EndpointType;
import com.redhat.cloud.notifications.models.PagerDutyProperties;
import com.redhat.cloud.notifications.models.SystemSubscriptionProperties;
import com.redhat.cloud.notifications.models.WebhookProperties;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.NoResultException;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotFoundException;

import javax.annotation.Nullable;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.redhat.cloud.notifications.models.EndpointStatus.READY;

@ApplicationScoped
public class EndpointRepository {
    @Inject
    EntityManager entityManager;

    @Inject
    WorkspaceRepository workspaceRepository;

    public void checkEndpointNameDuplicate(Endpoint endpoint) {

        String hql = "SELECT COUNT(*) FROM Endpoint WHERE name = :name AND orgId = :orgId";
        if (endpoint.getId() != null) {
            hql += " AND id != :endpointId";
        }

        TypedQuery<Long> query = entityManager.createQuery(hql, Long.class)
                .setParameter("name", endpoint.getName())
                .setParameter("orgId", endpoint.getOrgId());

        if (endpoint.getId() != null) {
            query.setParameter("endpointId", endpoint.getId());
        }

        if (query.getSingleResult() > 0) {
            throw new BadRequestException("An endpoint with name [" + endpoint.getName() + "] already exists");
        }
    }

    @Transactional
    public Endpoint createEndpoint(Endpoint endpoint) {
        checkEndpointNameDuplicate(endpoint);
        entityManager.persist(endpoint);
        // If the endpoint properties are null, they won't be persisted.
        if (endpoint.getProperties() != null) {
            /*
             * As weird as it seems, we need the following line because the Endpoint instance was
             * deserialized from JSON and that JSON did not contain any information about the
             * @OneToOne relation from EndpointProperties to Endpoint.
             */
            endpoint.getProperties().setEndpoint(endpoint);
            switch (endpoint.getType()) {
                case ANSIBLE:
                case CAMEL:
                case WEBHOOK:
                case EMAIL_SUBSCRIPTION:
                case DRAWER:
                case PAGERDUTY:
                    entityManager.persist(endpoint.getProperties());
                default:
                    // Do nothing.
                    break;
            }
        }

        // CREATE operation - SEC-MON-REQ-1 compliance (EOI-1 pii_manipulation)
        Log.infof("[action: CREATE][resource_type: endpoint][resource_id: %s][org_id: %s][outcome: success] Endpoint created",
            endpoint.getId(), endpoint.getOrgId());

        return endpoint;
    }

    public List<Endpoint> getEndpointsPerCompositeType(String orgId, @Nullable String name, Set<CompositeEndpointType> type, Boolean activeOnly, Query limiter, boolean includeSystemIntegrations) {
        Query.Limit limit = limiter == null ? null : limiter.getLimit();
        Optional<Sort> sort = limiter == null ? Optional.empty() : Sort.getSort(limiter, null, Endpoint.SORT_FIELDS);

        Log.debugf("[org_id: %s][name: %s][composite_type: %s][active_only: %s][query: %s] Looking up endpoints in our database", orgId, name, type, activeOnly, limiter);

        List<Endpoint> endpoints = buildEndpointQuery(orgId, name, type, activeOnly, limit, sort, includeSystemIntegrations).getResultList();

        loadProperties(endpoints);

        Log.debugf("[org_id: %s] Returning list of endpoints: %s", orgId, endpoints);

        return endpoints;
    }

    protected TypedQuery<Endpoint> buildEndpointQuery(String orgId, String name, Set<CompositeEndpointType> type, Boolean activeOnly, Query.Limit limit, Optional<Sort> sort, boolean includeSystemIntegrations) {
        Set<EndpointType> basicTypes = type.stream().filter(c -> c.getSubType() == null).map(CompositeEndpointType::getType).collect(Collectors.toSet());
        Set<CompositeEndpointType> compositeTypes = type.stream().filter(c -> c.getSubType() != null).collect(Collectors.toSet());

        StringBuilder hql = new StringBuilder("SELECT e FROM Endpoint e WHERE ");

        // OrgId filter
        if (orgId == null) {
            hql.append("e.orgId IS NULL");
        } else {
            if (includeSystemIntegrations) {
                // Build query for system integrations (orgId is null)
                hql.append("(e.orgId = :orgId OR e.orgId IS NULL)");
            } else {
                hql.append("e.orgId = :orgId");
            }
        }

        // Type filter
        if (!basicTypes.isEmpty() || !compositeTypes.isEmpty()) {
            hql.append(" AND (");
            if (!basicTypes.isEmpty()) {
                hql.append("e.compositeType.type IN (:endpointType)");
                if (!compositeTypes.isEmpty()) {
                    hql.append(" OR ");
                }
            }
            if (!compositeTypes.isEmpty()) {
                hql.append("e.compositeType IN (:compositeTypes)");
            }
            hql.append(")");
        }

        // Active filter
        if (activeOnly != null) {
            hql.append(" AND e.enabled = :enabled");
        }

        // Name filter
        if (name != null && !name.isEmpty()) {
            hql.append(" AND LOWER(e.name) LIKE :name");
        }

        // Sort
        sort.ifPresent(value -> hql.append(" ").append(value.getSortQuery()));

        TypedQuery<Endpoint> query = entityManager.createQuery(hql.toString(), Endpoint.class);

        // Set parameters
        if (orgId != null) {
            query.setParameter("orgId", orgId);
        }
        if (!basicTypes.isEmpty()) {
            query.setParameter("endpointType", basicTypes);
        }
        if (!compositeTypes.isEmpty()) {
            query.setParameter("compositeTypes", compositeTypes);
        }
        if (activeOnly != null) {
            query.setParameter("enabled", activeOnly);
        }
        if (name != null && !name.isEmpty()) {
            query.setParameter("name", "%" + name.toLowerCase() + "%");
        }

        // Set limit and offset
        if (limit != null) {
            query.setFirstResult(limit.getOffset());
            query.setMaxResults(limit.getLimit());
        }

        return query;
    }

    public EndpointType getEndpointTypeById(String orgId, UUID endpointId) {
        String query = "Select e.compositeType.type from Endpoint e WHERE e.orgId = :orgId AND e.id = :endpointId";
        try {
            return entityManager.createQuery(query, EndpointType.class)
                    .setParameter("orgId", orgId)
                    .setParameter("endpointId", endpointId)
                    .getSingleResult();
        } catch (NoResultException e) {
            throw new NotFoundException("Endpoint not found");
        }
    }

    public List<Endpoint> getSystemSubscriptionEndpoints(String orgId, EndpointType endpointType) {
        List<Endpoint> endpoints = getEndpointsPerCompositeType(orgId, null, Set.of(new CompositeEndpointType(endpointType)), null, null, false);
        loadProperties(endpoints);
        return endpoints;
    }

    public Optional<Endpoint> getSystemSubscriptionEndpoint(String orgId, SystemSubscriptionProperties properties, EndpointType endpointType) {
        return getSystemSubscriptionEndpoints(orgId, endpointType)
            .stream()
            .filter(endpoint -> properties.hasSameProperties(endpoint.getProperties(SystemSubscriptionProperties.class)))
            .findFirst();
    }

    public String resolveNextSystemSubscriptionEndpointName(List<Endpoint> existingEndpoints, EndpointType endpointType) {
        String baseName = EndpointType.DRAWER == endpointType ? "Drawer integration" : "Email integration";
        Set<String> existingNames = existingEndpoints.stream().map(Endpoint::getName).collect(Collectors.toSet());

        if (!existingNames.contains(baseName)) {
            return baseName;
        }

        int suffix = 1;
        while (existingNames.contains(baseName + " " + suffix)) {
            suffix++;
        }
        return baseName + " " + suffix;
    }

    public String resolveNextSystemSubscriptionEndpointName(String orgId, EndpointType endpointType) {
        List<Endpoint> endpoints = getEndpointsPerCompositeType(orgId, null, Set.of(new CompositeEndpointType(endpointType)), null, null, false);
        return resolveNextSystemSubscriptionEndpointName(endpoints, endpointType);
    }

    @Transactional
    public Endpoint createSystemSubscriptionEndpoint(String accountId, String orgId, SystemSubscriptionProperties properties, EndpointType endpointType, String name) {
        String label = EndpointType.DRAWER == endpointType ? "Drawer" : "Email";

        final Endpoint endpoint = new Endpoint();
        endpoint.setProperties(properties);
        endpoint.setAccountId(accountId);
        endpoint.setOrgId(orgId);
        // RHCLOUD-53876: org-scoped endpoints get their org's default workspace,
        // and system endpoints (orgId == null) get the system workspace.
        endpoint.setWorkspace(workspaceRepository.createOrGetDefaultWorkspace(orgId));
        endpoint.setEnabled(true);
        endpoint.setDescription(String.format("System %s endpoint", label.toLowerCase()));
        endpoint.setName(name);
        endpoint.setType(endpointType);
        endpoint.setStatus(READY);

        return createEndpoint(endpoint);
    }

    public Long getEndpointsCountPerCompositeType(String orgId, @Nullable String name, Set<CompositeEndpointType> type, Boolean activeOnly, boolean includeSystemIntegrations) {
        Set<EndpointType> basicTypes = type.stream().filter(c -> c.getSubType() == null).map(CompositeEndpointType::getType).collect(Collectors.toSet());
        Set<CompositeEndpointType> compositeTypes = type.stream().filter(c -> c.getSubType() != null).collect(Collectors.toSet());

        return buildAndExecuteEndpointCountQuery(orgId, name, basicTypes, compositeTypes, activeOnly, includeSystemIntegrations);
    }

    private Long buildAndExecuteEndpointCountQuery(String orgId, String name, Set<EndpointType> basicTypes, Set<CompositeEndpointType> compositeTypes, Boolean activeOnly, boolean includeSystemIntegrations) {
        StringBuilder hql = new StringBuilder("SELECT COUNT(e) FROM Endpoint e WHERE ");

        // OrgId filter
        if (orgId == null) {
            hql.append("e.orgId IS NULL");
        } else {
            if (includeSystemIntegrations) {
                hql.append("(e.orgId = :orgId OR e.orgId IS NULL)");
            } else {
                hql.append("e.orgId = :orgId");
            }
        }

        // Type filter
        if (!basicTypes.isEmpty() || !compositeTypes.isEmpty()) {
            hql.append(" AND (");
            if (!basicTypes.isEmpty()) {
                hql.append("e.compositeType.type IN (:endpointType)");
                if (!compositeTypes.isEmpty()) {
                    hql.append(" OR ");
                }
            }
            if (!compositeTypes.isEmpty()) {
                hql.append("e.compositeType IN (:compositeTypes)");
            }
            hql.append(")");
        }

        // Active filter
        if (activeOnly != null) {
            hql.append(" AND e.enabled = :enabled");
        }

        // Name filter
        if (name != null && !name.isEmpty()) {
            hql.append(" AND LOWER(e.name) LIKE :name");
        }

        TypedQuery<Long> query = entityManager.createQuery(hql.toString(), Long.class);

        // Set parameters
        if (orgId != null) {
            query.setParameter("orgId", orgId);
        }
        if (!basicTypes.isEmpty()) {
            query.setParameter("endpointType", basicTypes);
        }
        if (!compositeTypes.isEmpty()) {
            query.setParameter("compositeTypes", compositeTypes);
        }
        if (activeOnly != null) {
            query.setParameter("enabled", activeOnly);
        }
        if (name != null && !name.isEmpty()) {
            query.setParameter("name", "%" + name.toLowerCase() + "%");
        }

        return query.getSingleResult();
    }

    public Set<UUID> getExistingEndpointIds(String orgId, Set<UUID> endpointIds) {
        if (endpointIds == null || endpointIds.isEmpty()) {
            return Set.of();
        }
        String query = "SELECT e.id FROM Endpoint e WHERE e.orgId = :orgId AND e.id IN :ids";
        List<UUID> found = entityManager.createQuery(query, UUID.class)
                .setParameter("orgId", orgId)
                .setParameter("ids", endpointIds)
                .getResultList();
        return new HashSet<>(found);
    }

    public Endpoint getEndpoint(String orgId, UUID id) {
        String query = "SELECT e FROM Endpoint e WHERE e.orgId = :orgId AND e.id = :id";
        try {
            Endpoint endpoint = entityManager.createQuery(query, Endpoint.class)
                    .setParameter("id", id)
                    .setParameter("orgId", orgId)
                    .getSingleResult();
            loadProperties(endpoint);
            return endpoint;
        } catch (NoResultException e) {
            return null;
        }
    }

    @Transactional
    public boolean deleteEndpoint(String orgId, UUID id) {
        String query = "DELETE FROM Endpoint WHERE orgId = :orgId AND id = :id";
        int rowCount = entityManager.createQuery(query)
                .setParameter("id", id)
                .setParameter("orgId", orgId)
                .executeUpdate();

        boolean success = rowCount > 0;
        String outcome = success ? "success" : "failure";

        // DELETE operation - SEC-MON-REQ-1 compliance (EOI-1 pii_manipulation)
        Log.infof("[action: DELETE][resource_type: endpoint][resource_id: %s][org_id: %s][outcome: %s] Endpoint deleted",
            id, orgId, outcome);

        return success;
        // Actually, the endpoint targeting this should be repeatable
    }

    public boolean disableEndpoint(String orgId, UUID id) {
        return modifyEndpointStatus(orgId, id, false);
    }

    public boolean enableEndpoint(String orgId, UUID id) {
        return modifyEndpointStatus(orgId, id, true);
    }

    @Transactional
    boolean modifyEndpointStatus(String orgId, UUID id, boolean enabled) {
        String query = "UPDATE Endpoint SET enabled = :enabled, serverErrors = 0 WHERE orgId = :orgId AND id = :id";
        int rowCount = entityManager.createQuery(query)
                .setParameter("id", id)
                .setParameter("orgId", orgId)
                .setParameter("enabled", enabled)
                .executeUpdate();
        return rowCount > 0;
    }

    @Transactional
    public boolean updateEndpoint(Endpoint endpoint) {
        checkEndpointNameDuplicate(endpoint);
        // TODO Update could fail because the item did not exist, throw 404 in that case?
        // TODO Fix transaction so that we don't end up with half the updates applied
        String endpointQuery = "UPDATE Endpoint SET name = :name, description = :description, enabled = :enabled, serverErrors = 0 " +
                "WHERE orgId = :orgId AND id = :id";
        String webhookQuery = "UPDATE WebhookProperties SET url = :url, method = :method, " +
                "disableSslVerification = :disableSslVerification WHERE endpoint.id = :endpointId";
        String camelQuery = "UPDATE CamelProperties SET url = :url, extras = :extras, " +
                "disableSslVerification = :disableSslVerification WHERE endpoint.id = :endpointId";
        String pagerDutyQuery = "UPDATE PagerDutyProperties SET severity = :severity " +
                "WHERE endpoint.id = :endpointId";
        String systemSubscriptionQuery = "UPDATE SystemSubscriptionProperties SET onlyAdmins = :onlyAdmins, " +
                "groupId = :groupId, groupIds = :groupIds WHERE endpoint.id = :endpointId";

        int endpointRowCount = entityManager.createQuery(endpointQuery)
                .setParameter("name", endpoint.getName())
                .setParameter("description", endpoint.getDescription())
                .setParameter("enabled", endpoint.isEnabled())
                .setParameter("orgId", endpoint.getOrgId())
                .setParameter("id", endpoint.getId())
                .executeUpdate();

        boolean success;
        if (endpointRowCount == 0) {
            success = false;
        } else if (endpoint.getProperties() == null) {
            success = true;
        } else {
            switch (endpoint.getType()) {
                case ANSIBLE:
                case WEBHOOK:
                    WebhookProperties properties = endpoint.getProperties(WebhookProperties.class);
                    success = entityManager.createQuery(webhookQuery)
                            .setParameter("url", properties.getUrl())
                            .setParameter("method", properties.getMethod())
                            .setParameter("disableSslVerification", properties.getDisableSslVerification())
                            .setParameter("endpointId", endpoint.getId())
                            .executeUpdate() > 0;
                    break;
                case CAMEL:
                    CamelProperties cAttr = (CamelProperties) endpoint.getProperties();
                    success = entityManager.createQuery(camelQuery)
                            .setParameter("url", cAttr.getUrl())
                            .setParameter("disableSslVerification", cAttr.getDisableSslVerification())
                            .setParameter("endpointId", endpoint.getId())
                            .setParameter("extras", cAttr.getExtras())
                            .executeUpdate() > 0;
                    break;
                case PAGERDUTY:
                    PagerDutyProperties pdAttr = (PagerDutyProperties) endpoint.getProperties();
                    if (pdAttr.getSeverity() != null) {
                        success = entityManager.createQuery(pagerDutyQuery)
                                .setParameter("severity", pdAttr.getSeverity())
                                .setParameter("endpointId", endpoint.getId())
                                .executeUpdate() > 0;
                    } else {
                        success = true;
                    }
                    break;
                case EMAIL_SUBSCRIPTION:
                case DRAWER:
                    SystemSubscriptionProperties systemProperties = endpoint.getProperties(SystemSubscriptionProperties.class);
                    UUID groupId = systemProperties.getGroupId();
                    if (null == groupId) {
                        groupId = (systemProperties.getGroupIds() == null || systemProperties.getGroupIds().isEmpty()) ? null : Collections.min(systemProperties.getGroupIds());
                    }
                    success = entityManager.createQuery(systemSubscriptionQuery)
                            .setParameter("onlyAdmins", systemProperties.isOnlyAdmins())
                            .setParameter("groupId", groupId)
                            .setParameter("groupIds", systemProperties.getGroupIds())
                            .setParameter("endpointId", endpoint.getId())
                            .executeUpdate() > 0;
                    break;
                default:
                    success = true;
                    break;
            }
        }

        String outcome = success ? "success" : "failure";

        // UPDATE operation - SEC-MON-REQ-1 compliance (EOI-1 pii_manipulation)
        Log.infof("[action: UPDATE][resource_type: endpoint][resource_id: %s][org_id: %s][outcome: %s] Endpoint updated",
            endpoint.getId(), endpoint.getOrgId(), outcome);

        return success;
    }

    public void loadProperties(List<Endpoint> endpoints) {
        if (endpoints.isEmpty()) {
            return;
        }

        // Group endpoints in types and load in batches for each type.
        Set<Endpoint> endpointSet = new HashSet<>(endpoints);

        loadTypedProperties(WebhookProperties.class, endpointSet, EndpointType.ANSIBLE);
        loadTypedProperties(WebhookProperties.class, endpointSet, EndpointType.WEBHOOK);
        loadTypedProperties(CamelProperties.class, endpointSet, EndpointType.CAMEL);
        loadTypedProperties(SystemSubscriptionProperties.class, endpointSet, EndpointType.EMAIL_SUBSCRIPTION);
        loadTypedProperties(SystemSubscriptionProperties.class, endpointSet, EndpointType.DRAWER);
        loadTypedProperties(PagerDutyProperties.class, endpointSet, EndpointType.PAGERDUTY);
    }

    private <T extends EndpointProperties> void loadTypedProperties(Class<T> typedEndpointClass, Set<Endpoint> endpoints, EndpointType type) {
        Map<UUID, Endpoint> endpointsMap = endpoints
                .stream()
                .filter(e -> e.getType().equals(type))
                .collect(Collectors.toMap(Endpoint::getId, Function.identity()));

        if (endpointsMap.size() > 0) {
            String query = "FROM " + typedEndpointClass.getSimpleName() + " WHERE id IN (:ids)";
            List<T> propList = entityManager.createQuery(query, typedEndpointClass)
                    .setParameter("ids", endpointsMap.keySet())
                    .getResultList();
            for (T props : propList) {
                if (props != null) {
                    Endpoint endpoint = endpointsMap.get(props.getId());
                    endpoint.setProperties(props);
                }
            }
        }
    }

    public void loadEventTypes(List<Endpoint> endpoints) {
        if (endpoints.isEmpty()) {
            return;
        }
        List<UUID> ids = endpoints.stream().map(Endpoint::getId).toList();
        entityManager.createQuery(
            "SELECT DISTINCT e FROM Endpoint e " +
            "LEFT JOIN FETCH e.eventTypes ep " +
            "LEFT JOIN FETCH ep.application ap " +
            "LEFT JOIN FETCH ap.bundle " +
            "WHERE e.id IN (:ids)", Endpoint.class)
            .setParameter("ids", ids)
            .getResultList();
    }

    public Endpoint loadProperties(Endpoint endpoint) {
        if (endpoint == null) {
            Log.warn("Endpoint properties loading attempt with a null endpoint. It should never happen, this is a bug.");
            return null;
        }
        loadProperties(Collections.singletonList(endpoint));
        return endpoint;
    }

    /**
     * Checks if an endpoint exists in the database.
     * @param endpointUuid the UUID to look by.
     * @param orgId the OrgID to filter the endpoints with.
     * @return true if it exists, false otherwise.
     */
    public boolean existsByUuidAndOrgId(final UUID endpointUuid, final String orgId) {
        final String existsEndpointByUuid =
            "SELECT " +
                "1 " +
            "FROM " +
                "Endpoint AS e " +
            "WHERE " +
                "e.id = :endpointUuid " +
            "AND " +
                "e.orgId = :orgId";

        try {
            this.entityManager.createQuery(existsEndpointByUuid)
                .setParameter("endpointUuid", endpointUuid)
                .setParameter("orgId", orgId)
                .getSingleResult();

            return true;
        } catch (final NoResultException e) {
            return false;
        }
    }

    public Optional<Endpoint> getEndpointWithLinkedEventTypes(String orgId, UUID id, boolean includeSystemIntegrationFlag) {
        String query = "SELECT e FROM Endpoint e " +
            "LEFT JOIN FETCH e.eventTypes ep " +
            "LEFT JOIN FETCH ep.application ap " +
            "LEFT JOIN FETCH ap.bundle " +
            "WHERE e.id = :id AND ";

        String orgIdCriterion = "e.orgId = :orgId";
        if (includeSystemIntegrationFlag) {
            orgIdCriterion = "(e.orgId = :orgId or e.orgId is null)";
        }
        query += orgIdCriterion;

        try {
            Endpoint endpoint = entityManager.createQuery(query, Endpoint.class)
                .setParameter("id", id)
                .setParameter("orgId", orgId)
                .getSingleResult();
            loadProperties(endpoint);
            return Optional.of(endpoint);
        } catch (NoResultException e) {
            return Optional.empty();
        }
    }

    /**
     * Retrieves a list of endpoints ordered by their creation date in
     * ascending order —oldest first—.
     * @param orgId the organization to filter the integrations by.
     * @param limit the size of the list to retrieve.
     * @param offset the offset we should apply to skip the already read
     *               endpoints.
     * @return a list of endpoints.
     */
    public List<Endpoint> getNonSystemEndpointsByOrgIdWithLimitAndOffset(final Optional<String> orgId, final int limit, final int offset) {
        final StringBuilder queryDefinition = new StringBuilder();
        queryDefinition.append("FROM Endpoint ");

        orgId.ifPresentOrElse(
            s -> queryDefinition.append("WHERE orgId = :orgId "),
            () -> queryDefinition.append("WHERE orgId IS NOT NULL ")
        );

        queryDefinition.append("ORDER BY created ASC");

        final TypedQuery<Endpoint> query = this.entityManager.createQuery(queryDefinition.toString(), Endpoint.class);
        orgId.ifPresent(s -> query.setParameter("orgId", s));

        return query
            .setFirstResult(offset)
            .setMaxResults(limit)
            .getResultList();
    }

    @Transactional
    public int deleteOrphanEmailIntegrations(String orgId) {
        StringBuilder hql = new StringBuilder("DELETE FROM Endpoint e "
            + "WHERE e.compositeType.type = :endpointType "
            + "AND e.created < :gracePeriod "
            + "AND NOT EXISTS (SELECT 1 FROM EndpointEventType eet WHERE eet.endpoint = e) "
            + "AND NOT EXISTS (SELECT 1 FROM BehaviorGroupAction bga WHERE bga.endpoint = e) "
            + "AND NOT EXISTS (SELECT 1 FROM NotificationHistory nh WHERE nh.endpoint = e)");
        if (orgId != null) {
            hql.append(" AND e.orgId = :orgId");
        }
        var query = entityManager.createQuery(hql.toString())
            .setParameter("endpointType", EndpointType.EMAIL_SUBSCRIPTION)
            .setParameter("gracePeriod", LocalDateTime.now(ZoneId.of("UTC")).minusHours(1));
        if (orgId != null) {
            query.setParameter("orgId", orgId);
        }
        int deleted = query.executeUpdate();
        Log.infof("[action: DELETE][resource_type: endpoint][org_id: %s][outcome: success] Deleted %d orphan email integrations",
            orgId != null ? orgId : "all", deleted);
        return deleted;
    }
}
