package com.nexus.shield.autoconfigure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.security.PublicKey;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;

import com.nexus.shield.common.KeyProvider;

public class NexusShieldHealthIndicatorTest {

    private final KeyProvider keyProvider = mock(KeyProvider.class);
    private final NexusShieldHealthIndicator indicator = new NexusShieldHealthIndicator(keyProvider);

    @Test
    public void healthUpWhenKeysAvailable() {
        when(keyProvider.getActiveKeyIds()).thenReturn(List.of("key-1"));
        when(keyProvider.getPublicKey("key-1")).thenReturn(mock(PublicKey.class));

        Health health = indicator.health();

        assertEquals(Status.UP, health.getStatus());
        assertEquals(1, health.getDetails().get("activeKeys"));
    }

    @Test
    public void healthDownWhenEmptyKeyList() {
        when(keyProvider.getActiveKeyIds()).thenReturn(List.of());

        Health health = indicator.health();

        assertEquals(Status.DOWN, health.getStatus());
    }

    @Test
    public void healthDownWhenNullKeyList() {
        when(keyProvider.getActiveKeyIds()).thenReturn(null);

        Health health = indicator.health();

        assertEquals(Status.DOWN, health.getStatus());
    }

    @Test
    public void healthDownWhenExceptionThrown() {
        when(keyProvider.getActiveKeyIds()).thenThrow(new RuntimeException("KMS unreachable"));

        Health health = indicator.health();

        assertEquals(Status.DOWN, health.getStatus());
    }
}
