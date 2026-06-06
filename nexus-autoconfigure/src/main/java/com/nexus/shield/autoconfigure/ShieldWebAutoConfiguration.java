package com.nexus.shield.autoconfigure;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;

import com.nexus.shield.common.KeyProvider;
import com.nexus.shield.core.web.PublicKeyController;

/**
 * Auto-configuration for nexus-shield web endpoints. Registers the {@link PublicKeyController}
 * that exposes active RSA public keys in JWK Set format at {@code GET /nexus-shield/jwk}.
 * Only active for servlet-based web applications. The controller bean is {@link ConditionalOnMissingBean}
 * so applications can override the JWK endpoint if needed.
 */
@AutoConfiguration(after = ShieldCryptoAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ShieldWebAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public PublicKeyController publicKeyController(KeyProvider keyProvider) {
        return new PublicKeyController(keyProvider);
    }
}
