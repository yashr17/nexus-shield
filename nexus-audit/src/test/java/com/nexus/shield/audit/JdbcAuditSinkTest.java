package com.nexus.shield.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import com.nexus.shield.common.AuditEvent;
import com.nexus.shield.common.FilterStage;
import com.nexus.shield.common.ShieldOutcome;

public class JdbcAuditSinkTest {

    private static final String CREATE_TABLE = "CREATE TABLE nexus_audit_log (" +
            "  id            BIGINT AUTO_INCREMENT PRIMARY KEY," +
            "  timestamp     TIMESTAMP," +
            "  latency_ms    BIGINT," +
            "  endpoint      VARCHAR(255)," +
            "  http_method   VARCHAR(10)," +
            "  client_fp     VARCHAR(255)," +
            "  key_id        VARCHAR(255)," +
            "  algorithm_id  VARCHAR(50)," +
            "  encrypted     BOOLEAN," +
            "  outcome_code  VARCHAR(100)," +
            "  status        INTEGER," +
            "  exception_type VARCHAR(255)" +
            ")";

    private DataSource dataSource;
    private JdbcAuditSink sink;
    private JdbcTemplate jdbc;

    @BeforeEach
    public void setup() {
        EmbeddedDatabase database = new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .build();

        dataSource = database;
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute(CREATE_TABLE);
        sink = new JdbcAuditSink(dataSource);
    }

    @AfterEach
    public void shutdown() {
        ((EmbeddedDatabase) dataSource).shutdown();
    }

    @Test
    public void recordInsertsOneRow() {
        AuditEvent event = buildAuditEvent();
        sink.record(event);
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM nexus_audit_log", Integer.class);
        assertEquals(1, count);
    }

    @Test
    public void recordPersistsCorrectValues() {
        AuditEvent event = buildAuditEvent();
        sink.record(event);
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM nexus_audit_log");
        assertEquals("POST", row.get("HTTP_METHOD"));
        assertEquals("NS-1", row.get("ALGORITHM_ID"));
        assertEquals(67L, row.get("LATENCY_MS"));
        assertEquals(200, row.get("STATUS"));
        assertEquals(true, row.get("ENCRYPTED"));
        assertEquals("/test/jdbc-audit-sink", row.get("ENDPOINT"));
        assertEquals(ShieldOutcome.SUCCESS.name(), row.get("OUTCOME_CODE"));
    }

    private AuditEvent buildAuditEvent() {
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
                ShieldOutcome.SUCCESS,
                200,
                null);
    }
}
