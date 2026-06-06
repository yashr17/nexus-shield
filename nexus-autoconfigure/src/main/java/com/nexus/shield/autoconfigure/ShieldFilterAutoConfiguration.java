package com.nexus.shield.autoconfigure;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.web.servlet.HandlerMapping;

import com.nexus.shield.common.KeyProvider;
import com.nexus.shield.core.audit.AuditDispatcher;
import com.nexus.shield.core.bypass.ShieldBypassRegistry;
import com.nexus.shield.core.config.ShieldDebugProperties;
import com.nexus.shield.core.config.ShieldProperties;
import com.nexus.shield.core.filter.AuditFilter;
import com.nexus.shield.core.filter.DecryptionFilter;
import com.nexus.shield.core.filter.EncryptionFilter;
import com.nexus.shield.core.filter.KeyResolutionFilter;
import com.nexus.shield.core.filter.ShieldContextFilter;
import com.nexus.shield.core.filter.SignatureVerificationFilter;
import com.nexus.shield.crypto.HmacSigner;
import com.nexus.shield.crypto.ShieldCryptoEngine;

/**
 * Auto-configuration that registers the nexus-shield servlet filter chain as ordered
 * {@link FilterRegistrationBean} instances. All filters are mapped to {@code /*} and ordered so that
 * the chain runs: {@code AuditFilter(0)} → {@code ShieldContextFilter(1)} → {@code KeyResolutionFilter(2)}
 * → {@code SignatureVerificationFilter(3)} → {@code DecryptionFilter(4)} → {@code EncryptionFilter(5)}.
 *
 * <p>Only active for servlet-based web applications with {@code nexus.shield.enabled=true} (the default).
 * Each filter bean is {@link ConditionalOnMissingBean} so applications can replace individual filters.
 */
@AutoConfiguration(after = { ShieldCryptoAutoConfiguration.class, ShieldAuditAutoConfiguration.class })
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "nexus.shield.enabled", havingValue = "true", matchIfMissing = true)
public class ShieldFilterAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(ShieldFilterAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean(AuditFilter.class)
    public FilterRegistrationBean<AuditFilter> auditFilter(AuditDispatcher auditDispatcher, ShieldProperties shieldProperties) {
        FilterRegistrationBean<AuditFilter> bean = new FilterRegistrationBean<>();
        bean.setFilter(new AuditFilter(auditDispatcher, shieldProperties));
        bean.setOrder(0);
        bean.addUrlPatterns("/*");
        return bean;
    }

    @Bean
    @ConditionalOnMissingBean(ShieldContextFilter.class)
    public FilterRegistrationBean<ShieldContextFilter> shieldContextFilter(ShieldProperties properties,
            List<HandlerMapping> handlerMappings, ObjectProvider<ShieldBypassRegistry> bypassRegistry) {
        FilterRegistrationBean<ShieldContextFilter> bean = new FilterRegistrationBean<>();
        bean.setFilter(new ShieldContextFilter(properties, handlerMappings, bypassRegistry.getIfAvailable()));
        bean.setOrder(1);
        bean.addUrlPatterns("/*");
        return bean;
    }

    @Bean
    @ConditionalOnMissingBean(KeyResolutionFilter.class)
    public FilterRegistrationBean<KeyResolutionFilter> keyResolutionFilter(KeyProvider keyProvider, ShieldCryptoEngine cryptoEngine) {
        FilterRegistrationBean<KeyResolutionFilter> bean = new FilterRegistrationBean<>();
        bean.setFilter(new KeyResolutionFilter(keyProvider, cryptoEngine));
        bean.setOrder(2);
        bean.addUrlPatterns("/*");
        return bean;
    }

    @Bean
    @ConditionalOnMissingBean(SignatureVerificationFilter.class)
    public FilterRegistrationBean<SignatureVerificationFilter> signatureVerificationFilter(HmacSigner hmacSigner, ShieldProperties shieldProperties) {
        FilterRegistrationBean<SignatureVerificationFilter> bean = new FilterRegistrationBean<>();
        bean.setFilter(new SignatureVerificationFilter(hmacSigner, shieldProperties));
        bean.setOrder(3);
        bean.addUrlPatterns("/*");
        return bean;
    }

    @Bean
    @ConditionalOnMissingBean(DecryptionFilter.class)
    public FilterRegistrationBean<DecryptionFilter> decryptionFilter(ShieldCryptoEngine cryptoEngine,
            ShieldDebugProperties debugProperties, Environment environment) {
        boolean isProd = environment.matchesProfiles("prod", "production");
        boolean logPlaintext = debugProperties.logPlaintext() && !isProd;
        if (debugProperties.logPlaintext() && isProd) {
            log.warn("nexus-shield: nexus.shield.debug.log-plaintext suppressed in production profile");
        }
        FilterRegistrationBean<DecryptionFilter> bean = new FilterRegistrationBean<>();
        bean.setFilter(new DecryptionFilter(cryptoEngine, logPlaintext));
        bean.setOrder(4);
        bean.addUrlPatterns("/*");
        return bean;
    }

    @Bean
    @ConditionalOnMissingBean(EncryptionFilter.class)
    public FilterRegistrationBean<EncryptionFilter> encryptionFilter(ShieldCryptoEngine cryptoEngine,
            ShieldDebugProperties debugProperties, Environment environment) {
        boolean isProd = environment.matchesProfiles("prod", "production");
        boolean logPlaintext = debugProperties.logPlaintext() && !isProd;
        FilterRegistrationBean<EncryptionFilter> bean = new FilterRegistrationBean<>();
        bean.setFilter(new EncryptionFilter(cryptoEngine, logPlaintext));
        bean.setOrder(5);
        bean.addUrlPatterns("/*");
        return bean;
    }
}
