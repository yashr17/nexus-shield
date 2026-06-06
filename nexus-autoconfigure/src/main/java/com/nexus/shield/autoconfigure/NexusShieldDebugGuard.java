package com.nexus.shield.autoconfigure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.Environment;

import com.nexus.shield.core.config.ShieldDebugProperties;
import com.nexus.shield.core.config.ShieldProperties;

/**
 * Prints startup banners and enforces production-profile safety warnings for nexus-shield
 * debug features. Runs on {@link ApplicationReadyEvent}, after all beans are fully initialized.
 *
 * <p>Three conditions are checked:
 * <ul>
 *   <li>Shield globally disabled → logs a prominent warning banner.</li>
 *   <li>Debug features enabled in a non-production profile → logs a debug-mode active banner.</li>
 *   <li>Debug features enabled in a production profile ({@code prod} or {@code production}) →
 *       logs a loud {@code ERROR} explaining that the features are suppressed.</li>
 * </ul>
 */
public class NexusShieldDebugGuard implements ApplicationListener<ApplicationReadyEvent> {

    private static final Logger log = LoggerFactory.getLogger(NexusShieldDebugGuard.class);

    private static final String BORDER =
            "================================================================";

    private final ShieldProperties shieldProperties;
    private final ShieldDebugProperties debugProperties;
    private final Environment environment;

    public NexusShieldDebugGuard(ShieldProperties shieldProperties,
            ShieldDebugProperties debugProperties, Environment environment) {
        this.shieldProperties = shieldProperties;
        this.debugProperties = debugProperties;
        this.environment = environment;
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        if (!shieldProperties.enabled()) {
            log.warn("\n{}\n  NEXUS-SHIELD: SHIELD IS DISABLED\n"
                    + "  All requests pass through unencrypted.\n"
                    + "  Set nexus.shield.enabled=true to re-enable.\n{}",
                    BORDER, BORDER);
        }

        boolean anyDebugEnabled = debugProperties.logPlaintext() || debugProperties.actuatorBypassEnabled();
        if (!anyDebugEnabled) {
            return;
        }

        boolean isProd = environment.matchesProfiles("prod", "production");
        if (isProd) {
            log.error("\n{}\n  NEXUS-SHIELD: DEBUG FEATURES SUPPRESSED IN PRODUCTION\n"
                    + "  nexus.shield.debug.* properties are set but the active profile\n"
                    + "  is 'prod' or 'production'. All debug features are disabled.\n"
                    + "  Remove debug configuration before deploying to production.\n{}",
                    BORDER, BORDER);
        } else {
            log.warn("\n{}\n  NEXUS-SHIELD: DEBUG MODE ACTIVE\n"
                    + "  logPlaintext={} | actuatorBypassEnabled={}\n"
                    + "  Plaintext payloads may appear in logs.\n"
                    + "  This must not be enabled in production.\n{}",
                    BORDER, debugProperties.logPlaintext(), debugProperties.actuatorBypassEnabled(), BORDER);
        }
    }
}
