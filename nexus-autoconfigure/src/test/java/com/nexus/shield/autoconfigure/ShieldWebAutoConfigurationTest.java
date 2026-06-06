package com.nexus.shield.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.nexus.shield.common.KeyProvider;
import com.nexus.shield.core.web.PublicKeyController;

public class ShieldWebAutoConfigurationTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ShieldCryptoAutoConfiguration.class, ShieldWebAutoConfiguration.class));

    @Test
    public void publicKeyControllerRegisteredWhenKeyProviderPresent() {
        runner.withUserConfiguration(KeyProviderConfig.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(PublicKeyController.class);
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
