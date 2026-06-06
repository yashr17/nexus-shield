package com.nexus.shield.core.bypass;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.AntPathMatcher;

/**
 * In-memory registry of runtime path bypass entries, each with a TTL. Used by
 * {@link com.nexus.shield.core.filter.ShieldContextFilter} to check whether an incoming request path
 * should be bypassed for a limited time window (e.g. during debugging or incident response).
 *
 * <p>Bypass entries are added via the {@code POST /actuator/nexus-shield-bypass} endpoint when
 * {@code nexus.shield.debug.actuator-bypass-enabled=true}. Expired entries are lazily removed on
 * each {@link #isBypassed} call. Thread-safe via {@link ConcurrentHashMap}.
 */
public class ShieldBypassRegistry {

    private static final Logger log = LoggerFactory.getLogger(ShieldBypassRegistry.class);

    private final ConcurrentHashMap<String, Instant> entries = new ConcurrentHashMap<>();
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    /**
     * Adds a bypass entry for {@code pattern} that expires after {@code ttlSeconds} seconds.
     * If a bypass for the same pattern already exists it is replaced. The {@code reason} is
     * logged at {@code WARN} level as a mandatory audit trail — bypasses must always be justified.
     */
    public void addBypass(String pattern, int ttlSeconds, String reason) {
        Instant expiry = Instant.now().plusSeconds(ttlSeconds);
        entries.put(pattern, expiry);
        log.warn("nexus-shield bypass added: pattern={} ttlSeconds={} expiresAt={} reason={}",
                pattern, ttlSeconds, expiry, reason);
    }

    /**
     * Returns {@code true} if {@code path} matches any non-expired bypass pattern, cleaning up
     * expired entries as a side effect. Returns {@code false} if no entry matches or all matching
     * entries have expired.
     */
    public boolean isBypassed(String path) {
        Instant now = Instant.now();
        boolean bypassed = false;
        for (Map.Entry<String, Instant> entry : entries.entrySet()) {
            if (entry.getValue().isBefore(now)) {
                entries.remove(entry.getKey(), entry.getValue());
                log.debug("nexus-shield bypass expired and removed: pattern={}", entry.getKey());
                continue;
            }
            if (pathMatcher.match(entry.getKey(), path)) {
                bypassed = true;
            }
        }
        return bypassed;
    }

    /**
     * Returns a snapshot of all currently active (non-expired) bypass entries as an immutable
     * map of {@code pattern → expiresAt}.
     */
    public Map<String, Instant> activeEntries() {
        Instant now = Instant.now();
        Map<String, Instant> active = new HashMap<>();
        for (Map.Entry<String, Instant> entry : entries.entrySet()) {
            if (!entry.getValue().isBefore(now)) {
                active.put(entry.getKey(), entry.getValue());
            }
        }
        return active;
    }
}
