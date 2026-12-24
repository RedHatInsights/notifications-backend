package com.redhat.cloud.notifications.db.repositories;

import com.redhat.cloud.notifications.models.SubscriptionChangeLog;
import com.redhat.cloud.notifications.models.SubscriptionType;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import java.util.UUID;

@ApplicationScoped
public class SubscriptionChangeLogRepository {

    @Inject
    EntityManager entityManager;

    /**
     * Logs a subscription state change using JPA persistence.
     * <p>
     * Uses {@code entityManager.persist()} instead of native SQL so that the
     * {@link SubscriptionChangeLog} entity mapping is the single source of truth:
     * the {@code SubscriptionTypeConverter} and {@code CreationTimestamped.prePersist()}
     * callback are invoked automatically.
     * <p>
     * This method uses the default {@code REQUIRED} transaction propagation, so it
     * joins the caller's transaction. This is deliberate: the audit row and the
     * subscription change are atomic, ensuring the log never records a change that
     * was rolled back. Under normal operation the INSERT cannot fail (UUID PK is
     * always unique, FK on event_type_id is valid because the caller just upserted
     * on the same event type).
     */
    @Transactional
    public void logChange(String orgId, String userId, UUID eventTypeId, SubscriptionType subscriptionType, boolean subscribed) {
        SubscriptionChangeLog log = new SubscriptionChangeLog();
        log.setId(UUID.randomUUID());
        log.setOrgId(orgId);
        log.setUserId(userId);
        log.setEventTypeId(eventTypeId);
        log.setSubscriptionType(subscriptionType);
        log.setSubscribed(subscribed);
        entityManager.persist(log);
    }
}
