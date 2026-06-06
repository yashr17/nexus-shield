package com.nexus.shield.core.filter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import com.nexus.shield.common.FilterStage;
import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.common.ShieldCryptoException;
import com.nexus.shield.common.ShieldOutcome;
import com.nexus.shield.core.wrapper.DecryptedRequestWrapper;
import com.nexus.shield.crypto.ShieldCryptoEngine;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Fourth filter in the nexus-shield chain. Reads the ciphertext from either the pre-parsed
 * {@link ShieldContext#getCipherBody()} (set by {@code SignatureVerificationFilter} when signing is active)
 * or directly from the request input stream (base64url-decoded). Decrypts using AES-256-GCM
 * with the derived request key and IV, then wraps the plaintext in a {@link DecryptedRequestWrapper}
 * so downstream handlers see ordinary request content.
 *
 * <p>AES-GCM authentication-tag failure and base64url decode errors both map to HTTP 422 ({@code DECRYPTION_FAILED}).
 */
public class DecryptionFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(DecryptionFilter.class);

    private final ShieldCryptoEngine cryptoEngine;
    private final boolean logPlaintext;

    public DecryptionFilter(ShieldCryptoEngine cryptoEngine) {
        this(cryptoEngine, false);
    }

    public DecryptionFilter(ShieldCryptoEngine cryptoEngine, boolean logPlaintext) {
        this.cryptoEngine = cryptoEngine;
        this.logPlaintext = logPlaintext;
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

        try {
            byte[] cipherBytes = shieldContext.getCipherBody() != null
                    ? shieldContext.getCipherBody()
                    : Base64.getUrlDecoder().decode(request.getInputStream().readAllBytes());

            byte[] decryptedBytes = cryptoEngine.decrypt(cipherBytes, shieldContext.getRequestKey(),
                    shieldContext.getRequestIv());
            if (logPlaintext && log.isTraceEnabled()) {
                log.trace("[PLAINTEXT] decrypted request body: requestId={} body={}",
                        shieldContext.getRequestId(), new String(decryptedBytes, StandardCharsets.UTF_8));
            }
            DecryptedRequestWrapper decryptedRequest = new DecryptedRequestWrapper(request, decryptedBytes, shieldContext);
            chain.doFilter(decryptedRequest, response);

        } catch (IllegalArgumentException |  ShieldCryptoException e) {
            log.warn("decryption failed: requestId={}", shieldContext.getRequestId());
            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.DECRYPTION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.DECRYPTION_FAILED);
            FilterErrorWriter.write(response, 422, "DECRYPTION_FAILED");
            return;
        } catch (Exception e) {
            log.error("unexpected error during decryption: requestId={}", shieldContext.getRequestId(), e);
            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.DECRYPTION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.INTERNAL_ERROR);
            FilterErrorWriter.write(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "DECRYPTION_ERROR");
            return;
        }

    }
}
