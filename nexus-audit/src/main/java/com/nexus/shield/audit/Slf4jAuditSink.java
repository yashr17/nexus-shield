package com.nexus.shield.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.nexus.shield.common.AuditEvent;
import com.nexus.shield.common.AuditSink;
import com.nexus.shield.common.ShieldOutcome;

/**
 * {@link AuditSink} that writes structured audit events to SLF4J.
 * Log level is chosen based on {@link ShieldOutcome}: {@code INFO} for successful or bypassed requests,
 * {@code ERROR} for provider-unavailability, and {@code WARN} for all other error outcomes.
 * Arguments are passed lazily so no string formatting occurs if the log level is disabled.
 */
public class Slf4jAuditSink implements AuditSink {

    private static final Logger logger = LoggerFactory.getLogger(Slf4jAuditSink.class);

    private static final String LOG_FORMAT =
            "nexus-audit timestamp={} latencyMs={} outcome={} httpStatus={} path={} method={}" +
            " clientFp={} keyId={} algorithmId={} encrypted={} requestId={} filterStage={} exceptionType={}";

    @Override
    public void record(AuditEvent event) {
        ShieldOutcome outcome = event.outcome();

        Object[] args = {
            event.timestamp(),
            event.latencyMs(),
            outcome,
            event.httpStatus(),
            event.path(),
            event.method(),
            event.clientFp(),
            event.keyId(),
            event.algorithmId(),
            event.encrypted(),
            event.requestId(),
            event.filterStage(),
            event.exceptionType() != null ? event.exceptionType() : "-"
        };

        Runnable action = switch (outcome) {
            case SUCCESS, SHIELD_DISABLED, BYPASS_ACTIVE -> () -> logger.info(LOG_FORMAT, args);
            case KEY_PROVIDER_UNAVAILABLE                -> () -> logger.error(LOG_FORMAT, args);
            case MISSING_SHIELD_HEADERS, UNSUPPORTED_ALGORITHM, ALGORITHM_NOT_PERMITTED,
                    INVALID_SIGNATURE, MALFORMED_SECRET, MALFORMED_IV, KEY_NOT_FOUND,
                    DECRYPTION_FAILED, INTERNAL_ERROR    -> () -> logger.warn(LOG_FORMAT, args);
        };
        action.run();
    }
}
