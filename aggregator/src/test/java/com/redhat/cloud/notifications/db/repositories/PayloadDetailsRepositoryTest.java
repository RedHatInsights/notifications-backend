package com.redhat.cloud.notifications.db.repositories;

import com.redhat.cloud.notifications.TestLifecycleManager;
import com.redhat.cloud.notifications.helpers.ResourceHelpers;
import com.redhat.cloud.notifications.helpers.TestHelpers;
import com.redhat.cloud.notifications.models.Event;
import com.redhat.cloud.notifications.models.PayloadDetails;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static java.time.ZoneOffset.UTC;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@QuarkusTest
@QuarkusTestResource(TestLifecycleManager.class)
class PayloadDetailsRepositoryTest {

    @Inject
    PayloadDetailsRepository payloadDetailsRepository;

    @Inject
    ResourceHelpers helpers;

    @Inject
    EntityManager entityManager;

    @AfterEach
    void tearDown() {
        // Deleting the events cascades to the payload_details rows anchored to them.
        helpers.purgeEventAggregations();
    }

    @Test
    void saveAllSavesEveryRow() {
        Event event = createEvent();
        PayloadDetails first = new PayloadDetails(event, new JsonObject().put("n", 1));
        PayloadDetails second = new PayloadDetails(event, new JsonObject().put("n", 2));

        payloadDetailsRepository.saveAll(List.of(first, second));

        assertNotNull(entityManager.find(PayloadDetails.class, first.getId()));
        assertNotNull(entityManager.find(PayloadDetails.class, second.getId()));
    }

    @Test
    void saveAllRollsBackEveryRowWhenOneFails() {
        Event event = createEvent();
        PayloadDetails valid = new PayloadDetails(event, new JsonObject().put("n", 1));
        // Anchored to an event that does not exist: the foreign key rejects it when the transaction commits.
        Event missingEvent = new Event();
        missingEvent.setId(UUID.randomUUID());
        PayloadDetails invalid = new PayloadDetails(missingEvent, new JsonObject().put("n", 2));

        assertThrows(Exception.class, () -> payloadDetailsRepository.saveAll(List.of(valid, invalid)));

        entityManager.clear();
        assertNull(entityManager.find(PayloadDetails.class, valid.getId()));
        assertEquals(0L, entityManager.createQuery("SELECT COUNT(p) FROM PayloadDetails p WHERE p.eventId = :eventId", Long.class)
            .setParameter("eventId", event.getId()).getSingleResult());
    }

    private Event createEvent() {
        String payload = TestHelpers.generatePayloadContent("saveAllOrg", "rhel", "policies", "policyId", "hostId").toString();
        return helpers.addEventEmailAggregation("saveAllOrg", "rhel", "policies", LocalDateTime.now(UTC).minusHours(1), payload, false);
    }
}
