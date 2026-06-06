package com.nexus.shield.autoconfigure;

import java.util.concurrent.TimeUnit;

import com.nexus.shield.common.AuditEvent;
import com.nexus.shield.common.AuditSink;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Package-private {@link AuditSink} that publishes shield request metrics to Micrometer.
 * Increments the {@code nexus.shield.requests} counter and records the
 * {@code nexus.shield.request.duration} timer, both tagged with the outcome name.
 * Registered automatically by {@link ShieldMetricsAutoConfiguration} when Micrometer is present.
 */
class MicrometerAuditSink implements AuditSink {

    private final MeterRegistry registry;

    MicrometerAuditSink(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void record(AuditEvent event) {
        String outcome = event.outcome() != null ? event.outcome().name() : "UNKNOWN";
        Counter.builder("nexus.shield.requests")
                .tag("outcome", outcome)
                .register(registry)
                .increment();
        if(event.latencyMs() != null) {
            registry.timer("nexus.shield.request.duration", "outcome", outcome)
                    .record(event.latencyMs(), TimeUnit.MILLISECONDS);
        }
    }

}
