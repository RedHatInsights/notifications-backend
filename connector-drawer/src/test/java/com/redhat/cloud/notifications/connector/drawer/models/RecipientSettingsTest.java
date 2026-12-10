package com.redhat.cloud.notifications.connector.drawer.models;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RecipientSettingsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void testConstructorAndGetterForInternalUsernames() {
        RecipientSettings rs = new RecipientSettings(false, false, null, Set.of("alice"), Set.of("rhuser1"));
        assertEquals(Set.of("rhuser1"), rs.getInternalUsernames());
    }

    @Test
    void testFourArgConstructorLeavesInternalUsernamesNull() {
        RecipientSettings rs = new RecipientSettings(false, false, null, Set.of("alice"));
        assertNull(rs.getInternalUsernames());
    }

    @Test
    void testInequalityWithDifferentInternalUsernames() {
        RecipientSettings r1 = new RecipientSettings(false, false, null, Set.of("alice"), Set.of("rhuser1"));
        RecipientSettings r2 = new RecipientSettings(false, false, null, Set.of("alice"), Set.of("rhuser2"));
        assertNotEquals(r1, r2);
        assertNotEquals(r1.hashCode(), r2.hashCode());
    }

    @Test
    void testSerializationRoundTripWithSnakeCaseName() throws Exception {
        RecipientSettings rs = new RecipientSettings(true, false, UUID.randomUUID(), Set.of("alice"), Set.of("rhuser1"));
        String json = objectMapper.writeValueAsString(rs);
        // The internal usernames are serialized under the snake_case key shared with the resolver.
        org.junit.jupiter.api.Assertions.assertEquals(Set.of("rhuser1"),
            objectMapper.readValue(objectMapper.readTree(json).get("internal_usernames").toString(), Set.class));

        RecipientSettings roundTripped = objectMapper.readValue(json, RecipientSettings.class);
        assertEquals(Set.of("rhuser1"), roundTripped.getInternalUsernames());
        assertEquals(rs, roundTripped);
    }
}
