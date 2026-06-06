package com.nexus.shield.autoconfigure;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import com.nexus.shield.common.KeyProvider;
import com.nexus.shield.core.config.ShieldDebugProperties;
import com.nexus.shield.core.config.ShieldProperties;
import com.nexus.shield.crypto.HmacSigner;
import com.nexus.shield.crypto.LocalKeyProvider;
import com.nexus.shield.crypto.ShieldCryptoEngine;

/**
 * Auto-configuration for core crypto beans: {@link ShieldCryptoEngine}, {@link HmacSigner},
 * and {@link KeyProvider}. Registers a {@link LocalKeyProvider} only when no {@link KeyProvider}
 * bean is present and the active profile is not {@code prod} or {@code production}.
 * Also registers {@link NexusShieldStartupValidator} to fail fast if the key provider is misconfigured.
 * All beans are {@link ConditionalOnMissingBean} so applications can provide their own implementations.
 */
@AutoConfiguration
@EnableConfigurationProperties({ ShieldProperties.class, ShieldDebugProperties.class })
public class ShieldCryptoAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ShieldCryptoEngine shieldCryptoEngine() {
        return new ShieldCryptoEngine();
    }

    @Bean
    @ConditionalOnMissingBean(KeyProvider.class)
    @Profile({"!prod", "!production"})
    public LocalKeyProvider localKeyProvider() {
        return new LocalKeyProvider();
    }

    @Bean
    @ConditionalOnMissingBean
    public HmacSigner hmacSigner() {
        return new HmacSigner();
    }

    @Bean
    @ConditionalOnBean(KeyProvider.class)
    @ConditionalOnMissingBean
    public NexusShieldStartupValidator nexusShieldStartupValidator(KeyProvider keyProvider) {
        return new NexusShieldStartupValidator(keyProvider);
    }

    @Bean
    @ConditionalOnMissingBean
    public NexusShieldDebugGuard nexusShieldDebugGuard(ShieldProperties shieldProperties,
            ShieldDebugProperties debugProperties, Environment environment) {
        return new NexusShieldDebugGuard(shieldProperties, debugProperties, environment);
    }

}
