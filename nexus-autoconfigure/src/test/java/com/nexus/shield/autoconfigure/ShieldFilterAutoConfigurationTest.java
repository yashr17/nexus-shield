package com.nexus.shield.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;

import com.nexus.shield.core.filter.AuditFilter;
import com.nexus.shield.core.filter.DecryptionFilter;
import com.nexus.shield.core.filter.EncryptionFilter;
import com.nexus.shield.core.filter.KeyResolutionFilter;
import com.nexus.shield.core.filter.ShieldContextFilter;
import com.nexus.shield.core.filter.SignatureVerificationFilter;

public class ShieldFilterAutoConfigurationTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    ShieldCryptoAutoConfiguration.class, ShieldMetricsAutoConfiguration.class,
                    ShieldAuditAutoConfiguration.class, ShieldFilterAutoConfiguration.class));

    @Test
    public void allSixFilterBeansRegistered() {
        runner.run(context -> {
            assertThat(context.getBeansOfType(FilterRegistrationBean.class)).hasSize(6);
        });
    }

    @Test
    public void filterBeansHaveCorrectTypes() {
        runner.run(context -> {
            assertThat(context.getBeansOfType(FilterRegistrationBean.class).values())
                    .extracting(FilterRegistrationBean::getFilter)
                    .hasAtLeastOneElementOfType(AuditFilter.class)
                    .hasAtLeastOneElementOfType(ShieldContextFilter.class)
                    .hasAtLeastOneElementOfType(KeyResolutionFilter.class)
                    .hasAtLeastOneElementOfType(SignatureVerificationFilter.class)
                    .hasAtLeastOneElementOfType(DecryptionFilter.class)
                    .hasAtLeastOneElementOfType(EncryptionFilter.class);
        });
    }
}
