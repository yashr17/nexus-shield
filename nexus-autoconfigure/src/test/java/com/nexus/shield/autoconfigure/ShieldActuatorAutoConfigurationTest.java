package com.nexus.shield.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.nexus.shield.common.KeyProvider;

public class ShieldActuatorAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ShieldActuatorAutoConfiguration.class));

    @Test
    public void healthIndicatorRegisteredWhenKeyProviderPresent() {
        runner.withUserConfiguration(KeyProviderConfig.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(NexusShieldHealthIndicator.class);
                });
    }

    @Test
    public void healthIndicatorAbsentWhenNoKeyProvider() {
        runner.run(context -> {
            assertThat(context).doesNotHaveBean(NexusShieldHealthIndicator.class);
        });
    }

    @Configuration
    static class KeyProviderConfig {
        @Bean
        KeyProvider keyProvider() {
            return Mockito.mock(KeyProvider.class);
        }
    }
}
