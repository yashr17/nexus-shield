package com.nexus.shield.autoconfigure;

import java.util.List;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;

import com.nexus.shield.common.KeyProvider;

/**
 * Spring Boot Actuator {@link HealthIndicator} for the nexus-shield key provider.
 * Reports {@code UP} with the count of active key IDs when the provider is reachable and returns
 * at least one key, and {@code DOWN} otherwise. Registered automatically by
 * {@link ShieldActuatorAutoConfiguration} when the Actuator is on the classpath.
 */
public class NexusShieldHealthIndicator implements HealthIndicator {

    private final KeyProvider keyProvider;

    public NexusShieldHealthIndicator(KeyProvider keyProvider) {
        this.keyProvider = keyProvider;
    }

    @Override
    public Health health() {
        try {
            List<String> activeKeyIds =  keyProvider.getActiveKeyIds();
           
           if (activeKeyIds == null || activeKeyIds.isEmpty()) {
               return Health.down()
                       .withDetail("reason", "KeyProvider returned no active key IDs — check your key store configuration.")
                       .build();
           }
           String keyId = activeKeyIds.get(0);
           keyProvider.getPublicKey(keyId);
           return Health.up()
                   .withDetail("activeKeys", activeKeyIds.size())
                   .build();
        } catch (Exception e) {
            return Health.down()
                    .withDetail("reason", "Key resolution failed — check your KeyProvider configuration.")
                    .withException(e)
                    .build();
        }
    }

}
