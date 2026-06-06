package com.nexus.shield.core.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Externalized configuration for the nexus-shield filter chain, bound from the {@code nexus.shield.*}
 * namespace. All properties have safe defaults so the library works out-of-the-box without
 * any explicit configuration.
 *
 * @param enabled            whether the shield filter chain is active (default {@code true})
 * @param defaultMode        {@code opt-in} (only annotated or pattern-matched endpoints are shielded)
 *                           or {@code opt-out} (all endpoints are shielded unless excluded); default {@code opt-in}
 * @param signingEnabled     whether HMAC-SHA256 request signature verification is enforced (default {@code false})
 * @param shieldedPatterns   Ant-style path patterns that are always shielded (default empty)
 * @param unshieldedPatterns Ant-style path patterns that are always bypassed (default {@code /actuator/**})
 * @param allowedAlgorithms  algorithm suite identifiers accepted by this server (default {@code ["NS-1"]});
 *                           unknown identifiers produce {@code 400 UNSUPPORTED_ALGORITHM},
 *                           known but unlisted identifiers produce {@code 400 ALGORITHM_NOT_PERMITTED}
 */
@ConfigurationProperties(prefix = "nexus.shield")
public record ShieldProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("opt-in") String defaultMode,
        @DefaultValue("false") boolean signingEnabled,
        @DefaultValue({}) List<String> shieldedPatterns,
        @DefaultValue("/actuator/**") List<String> unshieldedPatterns,
        @DefaultValue("NS-1") List<String> allowedAlgorithms) {

    public static final String DEFAULT_MODE_OPT_IN = "opt-in";
    public static final String DEFAULT_MODE_OPT_OUT = "opt-out";
}
