package com.nexus.shield.autoconfigure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.nexus.shield.common.AuditEvent;
import com.nexus.shield.common.FilterStage;
import com.nexus.shield.common.ShieldOutcome;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class MicrometerAuditSinkTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final MicrometerAuditSink sink = new MicrometerAuditSink(registry);

    @Test
    void recordIncrementsCounter() {
        sink.record(buildEvent(100L, ShieldOutcome.SUCCESS));

        assertEquals(1.0, registry.counter("nexus.shield.requests", "outcome", "SUCCESS").count());
    }

    @Test
    void recordWithLatencyRecordsTimer() {
        sink.record(buildEvent(250L, ShieldOutcome.SUCCESS));

        assertEquals(1, registry.timer("nexus.shield.request.duration", "outcome", "SUCCESS").count());
    }

    @Test
    void recordWithoutLatencySkipsTimer() {
        sink.record(buildEvent(null, ShieldOutcome.SUCCESS));

        assertEquals(0, registry.timer("nexus.shield.request.duration", "outcome", "SUCCESS").count());
    }

    @Test
    void recordWithNullOutcomeFallsBackToUnknown() {
        sink.record(buildEvent(100L, null));

        assertEquals(1.0, registry.counter("nexus.shield.requests", "outcome", "UNKNOWN").count());
    }

    private AuditEvent buildEvent(Long latencyMs, ShieldOutcome outcome) {
        return new AuditEvent(
                Instant.now(), latencyMs, "/test", "GET", null,
                "key-1", "req-1", "NS-1", true,
                FilterStage.ENCRYPTION_FILTER, outcome, 200, null);
    }
}
