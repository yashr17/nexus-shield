package com.nexus.shield.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import com.nexus.shield.audit.JdbcAuditSink;
import com.nexus.shield.audit.Slf4jAuditSink;
import com.nexus.shield.core.audit.AuditDispatcher;

public class ShieldAuditAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ShieldAuditAutoConfiguration.class));

    @Test
    public void defaultContextRegistersSlfAndDispatcherButNotJdbc() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(Slf4jAuditSink.class);
            assertThat(context).hasSingleBean(AuditDispatcher.class);
            assertThat(context).doesNotHaveBean(JdbcAuditSink.class);
        });
    }

    @Test
    public void dataSourceBeanEnablesJdbcSink() {
        runner.withBean(DataSource.class, () -> new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).build())
                .run(context -> {
                    assertThat(context).hasSingleBean(JdbcAuditSink.class);
                });
    }
}
