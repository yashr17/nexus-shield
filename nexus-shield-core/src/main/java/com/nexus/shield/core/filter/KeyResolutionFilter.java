package com.nexus.shield.core.filter;

import java.io.IOException;
import java.security.PrivateKey;
import java.util.Base64;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import com.nexus.shield.common.FilterStage;
import com.nexus.shield.common.KeyNotFoundException;
import com.nexus.shield.common.KeyProvider;
import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.common.ShieldCryptoException;
import com.nexus.shield.common.ShieldHeaders;
import com.nexus.shield.common.ShieldOutcome;
import com.nexus.shield.crypto.ShieldCryptoEngine;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Second filter in the nexus-shield chain. Decodes the {@code X-Shield-Secret} header (base64url),
 * fetches the server RSA private key from {@link KeyProvider}, and calls
 * {@link ShieldCryptoEngine#deriveSessionKeys} to produce per-request AES-256 request/response keys
 * stored in the {@link ShieldContext}.
 *
 * <p>Skips processing when no {@link ShieldContext} attribute is present (bypassed or disabled requests).
 * Maps {@link KeyNotFoundException} → 404, {@link ShieldCryptoException} from the provider → 503 with
 * {@code Retry-After: 30}, and crypto-engine failure → 500.
 */
public class KeyResolutionFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(KeyResolutionFilter.class);

    private final KeyProvider keyProvider;
    private final ShieldCryptoEngine cryptoEngine;

    public KeyResolutionFilter(KeyProvider keyProvider, ShieldCryptoEngine cryptoEngine) {
        this.keyProvider = keyProvider;
        this.cryptoEngine = cryptoEngine;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // Retrieve the ShieldContext from the request attributes
        ShieldContext shieldContext = (ShieldContext) request.getAttribute(ShieldContext.ATTRIBUTE_KEY);

        if (shieldContext == null) {
            chain.doFilter(request, response);
            return;
        }

        byte[] masterSecretBytes = null;
        PrivateKey privateKey = null;

        try {
            masterSecretBytes = Base64.getUrlDecoder().decode(request.getHeader(ShieldHeaders.SECRET));
        } catch (IllegalArgumentException e) {
            log.warn("malformed secret header: requestId={}", shieldContext.getRequestId());
            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.KEY_RESOLUTION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.MALFORMED_SECRET);
            FilterErrorWriter.write(response, HttpServletResponse.SC_BAD_REQUEST, "MALFORMED_SECRET");
            return;
        }

        try {
            privateKey = keyProvider.getPrivateKey(shieldContext.getKeyId());
        } catch (KeyNotFoundException e) {
            log.warn("key not found: keyId={} requestId={}", shieldContext.getKeyId(), shieldContext.getRequestId());
            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.KEY_RESOLUTION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.KEY_NOT_FOUND);
            FilterErrorWriter.write(response, HttpServletResponse.SC_NOT_FOUND, "KEY_NOT_FOUND");
            return;
        } catch (ShieldCryptoException e) {
            log.error("key provider unavailable: keyId={} requestId={}", shieldContext.getKeyId(), shieldContext.getRequestId(), e);
            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.KEY_RESOLUTION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.KEY_PROVIDER_UNAVAILABLE);
            response.setHeader("Retry-After", "30");
            FilterErrorWriter.write(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "KEY_PROVIDER_UNAVAILABLE");
            return;
        }

        try {
            cryptoEngine.deriveSessionKeys(masterSecretBytes, privateKey, shieldContext);
            chain.doFilter(request, response);
        } catch (ShieldCryptoException e) {
            log.error("key resolution failed: requestId={}", shieldContext.getRequestId(), e);
            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.KEY_RESOLUTION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.INTERNAL_ERROR);
            FilterErrorWriter.write(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "INTERNAL_ERROR");
            return;
        } catch (Exception e) {
            log.error("unexpected error during key resolution: requestId={}", shieldContext.getRequestId(), e);
            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.KEY_RESOLUTION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.INTERNAL_ERROR);
            FilterErrorWriter.write(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "KEY_RESOLUTION_FAILED");
            return;
        }

    }
}
