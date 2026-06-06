package com.nexus.shield.autoconfigure;

import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation;

import com.nexus.shield.core.bypass.ShieldBypassRegistry;

/**
 * Spring Boot Actuator endpoint ({@code /actuator/nexus-shield-bypass}) for adding and listing
 * runtime bypass entries in {@link ShieldBypassRegistry}. Only registered when
 * {@code nexus.shield.debug.actuator-bypass-enabled=true}.
 *
 * <p>Adding a bypass requires a {@code pattern} (Ant-style path), {@code ttlSeconds} (expiry),
 * and a {@code reason} (mandatory audit trail logged at WARN). The bypass auto-expires — no manual
 * cleanup is required. Each bypassed request emits a {@code BYPASS_ACTIVE} audit event.
 */
@Endpoint(id = "nexus-shield-bypass")
public class NexusShieldBypassEndpoint {

    private final ShieldBypassRegistry registry;

    public NexusShieldBypassEndpoint(ShieldBypassRegistry registry) {
        this.registry = registry;
    }

    /**
     * Lists all currently active (non-expired) bypass entries.
     * Maps to {@code GET /actuator/nexus-shield-bypass}.
     */
    @ReadOperation
    public Map<String, Object> listBypasses() {
        Map<String, Instant> active = registry.activeEntries();
        Map<String, String> formatted = active.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().toString()));
        return Map.of("activeBypassCount", active.size(), "entries", formatted);
    }

    /**
     * Adds a bypass entry. Maps to {@code POST /actuator/nexus-shield-bypass} with a JSON body
     * containing {@code pattern}, {@code ttlSeconds}, and {@code reason}.
     */
    @WriteOperation
    public Map<String, Object> addBypass(String pattern, int ttlSeconds, String reason) {
        registry.addBypass(pattern, ttlSeconds, reason);
        return Map.of(
                "pattern", pattern,
                "ttlSeconds", ttlSeconds,
                "expiresAt", Instant.now().plusSeconds(ttlSeconds).toString(),
                "reason", reason);
    }
}
