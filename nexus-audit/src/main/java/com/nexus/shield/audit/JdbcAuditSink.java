package com.nexus.shield.audit;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.NonNull;

import com.nexus.shield.common.AuditEvent;
import com.nexus.shield.common.AuditSink;

/**
 * {@link AuditSink} that persists audit events to a relational database via JDBC.
 * Each event is inserted into the {@code nexus_audit_log} table using a parameterised SQL statement.
 * The target table must be created by the application; no DDL is executed automatically.
 */
public class JdbcAuditSink implements AuditSink {

    private final JdbcTemplate jdbcTemplate;
    private static final String INSERT_SQL =
    "INSERT INTO nexus_audit_log " +
    "(timestamp, latency_ms, endpoint, http_method, client_fp, key_id, algorithm_id, encrypted, outcome_code, status, exception_type) " +
    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";


    public JdbcAuditSink(@NonNull DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Override
    public void record(AuditEvent event) {
        jdbcTemplate.update(
            INSERT_SQL,
            event.timestamp(),
            event.latencyMs(),
            event.path(),
            event.method(),
            event.clientFp(),
            event.keyId(),
            event.algorithmId(),
            event.encrypted(),
            event.outcome().name(),
            event.httpStatus(),
            event.exceptionType()
        );
    }
}
