package com.nexus.shield.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.nexus.shield.common.KeyProvider;
import com.nexus.shield.crypto.HmacSigner;
import com.nexus.shield.crypto.LocalKeyProvider;
import com.nexus.shield.crypto.ShieldCryptoEngine;

public class ShieldCryptoAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ShieldCryptoAutoConfiguration.class));

    @Test
    public void defaultContextRegistersAllBeans() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(ShieldCryptoEngine.class);
            assertThat(context).hasSingleBean(KeyProvider.class);
            assertThat(context).hasSingleBean(HmacSigner.class);
        });
    }

    @Test
    public void prodProfileExcludesLocalKeyProvider() {
        runner.withPropertyValues("spring.profiles.active=prod")
                .withBean(KeyProvider.class, () -> Mockito.mock(KeyProvider.class))
                .run(context -> {
                    assertThat(context).doesNotHaveBean(LocalKeyProvider.class);
                });
    }

    @Test
    public void customKeyProviderSuppressesLocalKeyProvider() {
        runner.withBean(KeyProvider.class, () -> Mockito.mock(KeyProvider.class))
                .run(context -> {
                    assertThat(context).doesNotHaveBean(LocalKeyProvider.class);
                });
    }
}
