package com.nexus.shield.autoconfigure;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

import com.nexus.shield.common.KeyProvider;
import com.nexus.shield.core.bypass.ShieldBypassRegistry;

/**
 * Auto-configuration for Spring Boot Actuator integration. Registers a {@link NexusShieldHealthIndicator}
 * when the Actuator is on the classpath and a {@link com.nexus.shield.common.KeyProvider} bean exists.
 * The health indicator reports {@code DOWN} if the provider returns no active keys or throws on key resolution.
 */
@AutoConfiguration(after = ShieldCryptoAutoConfiguration.class)
@ConditionalOnClass(name = "org.springframework.boot.actuate.health.HealthIndicator")
public class ShieldActuatorAutoConfiguration {
    
    @Bean
    @ConditionalOnBean(KeyProvider.class)
    @ConditionalOnMissingBean
    public NexusShieldHealthIndicator nexusShieldHealthIndicator(KeyProvider keyProvider) {
        return new NexusShieldHealthIndicator(keyProvider);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = "nexus.shield.debug.actuator-bypass-enabled", havingValue = "true")
    public ShieldBypassRegistry shieldBypassRegistry() {
        return new ShieldBypassRegistry();
    }

    @Bean
    @ConditionalOnBean(ShieldBypassRegistry.class)
    @ConditionalOnMissingBean
    public NexusShieldBypassEndpoint nexusShieldBypassEndpoint(ShieldBypassRegistry registry) {
        return new NexusShieldBypassEndpoint(registry);
    }
}
