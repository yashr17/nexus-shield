package com.nexus.shield.audit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.nexus.shield.common.AuditEvent;
import com.nexus.shield.common.FilterStage;
import com.nexus.shield.common.ShieldOutcome;

public class Slf4jAuditSinkTest {

    private final Slf4jAuditSink sink = new Slf4jAuditSink();

    @Test
    public void recordSuccessOutcomeDoesNotThrow() {
        assertDoesNotThrow(() -> sink.record(buildAuditEvent(ShieldOutcome.SUCCESS)));
    }

    @Test
    public void recordKeyProviderUnavailableDoesNotThrow() {
        assertDoesNotThrow(() -> sink.record(buildAuditEvent(ShieldOutcome.KEY_PROVIDER_UNAVAILABLE)));
    }

    @Test
    public void recordErrorOutcomeDoesNotThrow() {
        assertDoesNotThrow(() -> sink.record(buildAuditEvent(ShieldOutcome.DECRYPTION_FAILED)));
    }

    private AuditEvent buildAuditEvent(ShieldOutcome outcome) {
        return new AuditEvent(
                Instant.now(),
                67L,
                "/test/jdbc-audit-sink",
                "POST",
                null,
                "keyId",
                "reqId",
                "NS-1",
                Boolean.TRUE,
                FilterStage.AUDIT_FILTER,
                outcome,
                200,
                null);
    }
}
