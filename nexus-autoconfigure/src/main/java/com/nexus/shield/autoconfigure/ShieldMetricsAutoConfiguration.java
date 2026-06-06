package com.nexus.shield.autoconfigure;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Auto-configuration for Micrometer-based shield metrics. Registers a {@link MicrometerAuditSink}
 * only when Micrometer is on the classpath and a {@code MeterRegistry} bean exists.
 * Emits a {@code nexus.shield.requests} counter and a {@code nexus.shield.request.duration} timer,
 * both tagged with the {@link com.nexus.shield.common.ShieldOutcome} name.
 */
@AutoConfiguration
@ConditionalOnClass(name = "io.micrometer.core.instrument.MeterRegistry")
public class ShieldMetricsAutoConfiguration {
    
    @Bean
    @ConditionalOnBean(MeterRegistry.class)
    @ConditionalOnMissingBean
    public MicrometerAuditSink micrometerAuditSink(MeterRegistry registry) {
        return new MicrometerAuditSink(registry);
    }
}
