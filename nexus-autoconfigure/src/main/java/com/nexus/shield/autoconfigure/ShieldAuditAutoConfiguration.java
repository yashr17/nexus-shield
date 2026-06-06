package com.nexus.shield.autoconfigure;

import java.util.List;

import javax.sql.DataSource;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import com.nexus.shield.audit.JdbcAuditSink;
import com.nexus.shield.audit.Slf4jAuditSink;
import com.nexus.shield.common.AuditSink;
import com.nexus.shield.core.audit.AuditDispatcher;

/**
 * Auto-configuration for audit beans. Registers a {@link Slf4jAuditSink} unconditionally,
 * a {@link JdbcAuditSink} when a {@link javax.sql.DataSource} bean is present, and the
 * {@link AuditDispatcher} that collects all registered {@link AuditSink} beans.
 * Runs after {@link ShieldMetricsAutoConfiguration} so the Micrometer sink is included if available.
 * The {@code AuditDispatcher} bean declares {@code destroyMethod = "shutdown"} for graceful stop.
 */
@AutoConfiguration(after = ShieldMetricsAutoConfiguration.class)
public class ShieldAuditAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public Slf4jAuditSink slf4jAuditSink() {
        return new Slf4jAuditSink();
    }

    @Bean
    @ConditionalOnBean(DataSource.class)
    @ConditionalOnMissingBean
    public JdbcAuditSink jdbcAuditSink(DataSource dataSource) {
        return new JdbcAuditSink(dataSource);
    }

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnMissingBean
    public AuditDispatcher auditDispatcher(List<AuditSink> auditSinks) {
        return new AuditDispatcher(auditSinks);
    }
}
