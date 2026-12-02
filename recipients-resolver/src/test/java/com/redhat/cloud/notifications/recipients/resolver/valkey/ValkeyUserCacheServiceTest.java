package com.redhat.cloud.notifications.recipients.resolver.valkey;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.redhat.cloud.notifications.recipients.config.RecipientsResolverConfig;
import com.redhat.cloud.notifications.recipients.model.User;
import io.vertx.mutiny.redis.client.RedisAPI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ValkeyUserCacheServiceTest {

    private ValkeyUserCacheService service;
    private RecipientsResolverConfig config;
    private RedisAPI valkey;

    @BeforeEach
    void setUp() throws Exception {
        service = new ValkeyUserCacheService();
        config = mock(RecipientsResolverConfig.class);
        valkey = mock(RedisAPI.class);

        when(config.isInMemoryDbEnabled()).thenReturn(true);
        when(config.getValkeyUserCacheTtl()).thenReturn(Duration.ofMinutes(10));

        service.config = config;
        service.objectMapper = new ObjectMapper();
        setPrivateField(service, "valkey", valkey);
    }

    @Test
    void testFormatKey() {
        assertEquals("recipients:users:org123:true", ValkeyUserCacheService.formatKey("org123", true));
        assertEquals("recipients:users:org123:false", ValkeyUserCacheService.formatKey("org123", false));
        assertEquals("recipients:users:my-org-id:true", ValkeyUserCacheService.formatKey("my-org-id", true));
    }

    @Test
    void testCacheUsersWritesWhenPayloadWithinLimit() {
        // Payload comfortably below the configured ceiling.
        when(config.getValkeyMaxMultiLength()).thenReturn(10_485_760);

        service.cacheUsers("org123", false, buildUsers(3));

        verify(valkey).setAndAwait(anyList());
    }

    @Test
    void testCacheUsersSkipsWriteWhenPayloadTooLarge() {
        // A tiny ceiling guarantees even a small payload exceeds it.
        when(config.getValkeyMaxMultiLength()).thenReturn(10);

        service.cacheUsers("org123", false, buildUsers(3));

        // The oversized payload must not be pushed to Valkey.
        verify(valkey, never()).setAndAwait(anyList());
    }

    @Test
    void testCacheUsersDoesNothingWhenInMemoryDbDisabled() {
        when(config.isInMemoryDbEnabled()).thenReturn(false);

        service.cacheUsers("org123", false, buildUsers(3));

        verify(valkey, never()).setAndAwait(anyList());
    }

    private static List<User> buildUsers(int count) {
        List<User> users = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            User user = new User();
            user.setId("id-" + i);
            user.setUsername("user-" + i);
            user.setEmail("user-" + i + "@example.com");
            user.setAdmin(i == 0);
            user.setLocaleCode("en");
            users.add(user);
        }
        return users;
    }

    private static void setPrivateField(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }
}
