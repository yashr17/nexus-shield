package com.nexus.shield.autoconfigure;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.event.ApplicationReadyEvent;

import com.nexus.shield.common.KeyProvider;

public class NexusShieldStartupValidatorTest {

    private final KeyProvider keyProvider = mock(KeyProvider.class);
    private final NexusShieldStartupValidator validator = new NexusShieldStartupValidator(keyProvider);
    private final ApplicationReadyEvent event = mock(ApplicationReadyEvent.class);

    @Test
    public void validatorPassesWhenKeysAvailable() {
        when(keyProvider.getActiveKeyIds()).thenReturn(List.of("key-1"));
        when(keyProvider.getPublicKey("key-1")).thenReturn(mock(PublicKey.class));
        when(keyProvider.getPrivateKey("key-1")).thenReturn(mock(PrivateKey.class));

        assertDoesNotThrow(() -> validator.onApplicationEvent(event));
    }

    @Test
    public void validatorFailsWhenEmptyKeyList() {
        when(keyProvider.getActiveKeyIds()).thenReturn(List.of());

        assertThrows(IllegalStateException.class, () -> validator.onApplicationEvent(event));
    }

    @Test
    public void validatorFailsWhenNullKeyList() {
        when(keyProvider.getActiveKeyIds()).thenReturn(null);

        assertThrows(IllegalStateException.class, () -> validator.onApplicationEvent(event));
    }

    @Test
    public void validatorFailsWhenKeyResolutionThrows() {
        when(keyProvider.getActiveKeyIds()).thenReturn(List.of("key-1"));
        when(keyProvider.getPrivateKey("key-1")).thenThrow(new RuntimeException("KMS down"));

        assertThrows(IllegalStateException.class, () -> validator.onApplicationEvent(event));
    }
}
