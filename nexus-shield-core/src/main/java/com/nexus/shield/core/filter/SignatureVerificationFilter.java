package com.nexus.shield.core.filter;

import java.io.IOException;
import java.util.Base64;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import com.nexus.shield.common.FilterStage;
import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.common.ShieldHeaders;
import com.nexus.shield.common.ShieldOutcome;
import com.nexus.shield.core.config.ShieldProperties;
import com.nexus.shield.crypto.HmacSigner;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Third filter in the nexus-shield chain (optional). Verifies the HMAC-SHA256 request signature
 * sent in the {@code X-Shield-Sig} header when {@code nexus.shield.signing-enabled=true}.
 *
 * <p>When signing is enabled, reads the raw request body (base64url ciphertext), decodes it,
 * and verifies the signature using the derived request key from {@link ShieldContext}.
 * The decoded cipher bytes are stored in {@link ShieldContext} so {@code DecryptionFilter}
 * does not need to re-read the (already consumed) input stream. Passes through when no
 * {@link ShieldContext} is present or signing is disabled.
 */
public class SignatureVerificationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(SignatureVerificationFilter.class);

    private final HmacSigner hmacSigner;
    private final ShieldProperties shieldProperties;

    public SignatureVerificationFilter(HmacSigner hmacSigner, ShieldProperties shieldProperties) {
        this.hmacSigner = hmacSigner;
        this.shieldProperties = shieldProperties;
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

        if (shieldContext == null || !shieldProperties.signingEnabled()) {
            chain.doFilter(request, response);
            return;
        }

        String signature = request.getHeader(ShieldHeaders.SIG);
        if (signature == null) {
            log.warn("missing signature header: requestId={}", shieldContext.getRequestId());
            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.SIGNATURE_VERIFICATION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.INVALID_SIGNATURE);
            FilterErrorWriter.write(response, HttpServletResponse.SC_BAD_REQUEST, "MISSING_SIGNATURE");
            return;
        }

        try {
            byte[] sig = Base64.getUrlDecoder().decode(signature);
            byte[] encodedBytes = request.getInputStream().readAllBytes();
            byte[] cipherBytes = Base64.getUrlDecoder().decode(encodedBytes);
            shieldContext.setCipherBody(cipherBytes);
            boolean valid = hmacSigner.verify(shieldContext.getRequestKey(), cipherBytes, sig);

            if (!valid) {
                log.warn("invalid signature: requestId={}", shieldContext.getRequestId());
                request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.SIGNATURE_VERIFICATION_FILTER);
                request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.INVALID_SIGNATURE);
                FilterErrorWriter.write(response, HttpServletResponse.SC_BAD_REQUEST, "INVALID_SIGNATURE");
                return; // don't call chain.doFilter()
            }

            chain.doFilter(request, response);
            return;
        } catch (IllegalArgumentException e) {
            log.warn("malformed signature or body: requestId={}", shieldContext.getRequestId());
            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.SIGNATURE_VERIFICATION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.INVALID_SIGNATURE);
            FilterErrorWriter.write(response, HttpServletResponse.SC_BAD_REQUEST, "INVALID_SIGNATURE");
        } catch (Exception e) {
            log.error("unexpected error during signature verification: requestId={}", shieldContext.getRequestId(), e);
            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.SIGNATURE_VERIFICATION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.INTERNAL_ERROR);
            FilterErrorWriter.write(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "INTERNAL_ERROR");
        }

    }
}
