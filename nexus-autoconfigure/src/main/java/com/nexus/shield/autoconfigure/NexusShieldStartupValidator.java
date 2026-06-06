package com.nexus.shield.autoconfigure;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;

import com.nexus.shield.common.KeyProvider;

/**
 * Validates the {@link KeyProvider} configuration at application startup by fetching active key IDs
 * and resolving the first key's public and private keys. Throws {@link IllegalStateException} if
 * the provider returns no keys or if key resolution fails, preventing a misconfigured application
 * from accepting traffic. Triggered on {@link ApplicationReadyEvent} and registered automatically by
 * {@link ShieldCryptoAutoConfiguration} when a {@link KeyProvider} bean is present.
 */
public class NexusShieldStartupValidator implements ApplicationListener<ApplicationReadyEvent> {

    private static final Logger log = LoggerFactory.getLogger(NexusShieldStartupValidator.class);

    private final KeyProvider keyProvider;

    public NexusShieldStartupValidator(KeyProvider keyProvider) {
        this.keyProvider = keyProvider;
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        List<String> activeKeyIds =  keyProvider.getActiveKeyIds();
        
        if (activeKeyIds == null || activeKeyIds.isEmpty()) {
            throw new IllegalStateException(
                    "Nexus Shield startup validation failed: KeyProvider returned no active key IDs. " +
                    "Ensure a KeyProvider bean is configured and your key store is reachable.");
        }

        String keyId = activeKeyIds.get(0);
        try {
            keyProvider.getPublicKey(keyId);
            keyProvider.getPrivateKey(keyId);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Nexus Shield startup validation failed: key resolution threw an exception for key ID '" + keyId + "'. " +
                    "Check your KeyProvider configuration.", e);
        }

        log.info("Nexus Shield key provider OK — active keys: {}", activeKeyIds.size());
    }

}
