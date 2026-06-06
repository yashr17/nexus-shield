package com.nexus.shield.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Debug and development configuration for nexus-shield, bound from the {@code nexus.shield.debug.*}
 * namespace. All features default to {@code false}. Debug features are silently suppressed and a
 * {@code WARN} is logged if the active Spring profile is {@code prod} or {@code production}.
 *
 * @param logPlaintext          when {@code true}, logs decrypted request bodies and pre-encryption
 *                              response bodies at {@code TRACE} level. Encryption is still applied on the wire.
 *                              Never active in production profiles — overridden to {@code false} with a warning.
 * @param actuatorBypassEnabled when {@code true}, enables the {@code POST /actuator/nexus-shield-bypass}
 *                              endpoint for adding runtime bypass entries with a TTL.
 *                              Never active in production profiles — overridden to {@code false} with a warning.
 */
@ConfigurationProperties(prefix = "nexus.shield.debug")
public record ShieldDebugProperties(
        @DefaultValue("false") boolean logPlaintext,
        @DefaultValue("false") boolean actuatorBypassEnabled) {
}
