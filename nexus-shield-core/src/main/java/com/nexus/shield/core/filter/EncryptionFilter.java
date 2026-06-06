package com.nexus.shield.core.filter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import com.nexus.shield.common.FilterStage;
import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.common.ShieldCryptoException;
import com.nexus.shield.common.ShieldHeaders;
import com.nexus.shield.common.ShieldOutcome;
import com.nexus.shield.core.wrapper.CapturedResponseWrapper;
import com.nexus.shield.crypto.ShieldCryptoEngine;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Fifth filter in the nexus-shield chain (response-side). Wraps the downstream response in a
 * {@link CapturedResponseWrapper} to buffer the response body before it is written to the client.
 * After the handler returns, encrypts the buffered body with AES-256-GCM using a freshly generated
 * random IV and the derived response key, then writes the ciphertext (base64url-encoded) along with
 * shield response headers ({@code X-Shield-IV}, {@code X-Shield-Version}, {@code X-Shield-Alg},
 * {@code X-Shield-Key-Id}, {@code X-Shield-Content-Type}).
 *
 * <p>Non-2xx responses are passed through unencrypted. Encryption failures produce HTTP 500.
 */
public class EncryptionFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(EncryptionFilter.class);

    private final ShieldCryptoEngine cryptoEngine;
    private final SecureRandom secureRandom = new SecureRandom();
    private final boolean logPlaintext;

    public EncryptionFilter(ShieldCryptoEngine cryptoEngine) {
        this(cryptoEngine, false);
    }

    public EncryptionFilter(ShieldCryptoEngine cryptoEngine, boolean logPlaintext) {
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
            CapturedResponseWrapper capturedResponse = new CapturedResponseWrapper(response);
            chain.doFilter(request, capturedResponse);

            if (!HttpStatus.valueOf(capturedResponse.getStatus()).is2xxSuccessful()) {
                log.debug("non-2xx response, skipping encryption: status={} requestId={}",
                        capturedResponse.getStatus(), shieldContext.getRequestId());
                String nonOkContentType = capturedResponse.getCapturedContentType();
                if (nonOkContentType != null) {
                    response.setContentType(nonOkContentType);
                }
                response.setStatus(capturedResponse.getStatus());
                response.getOutputStream().write(capturedResponse.getCapturedBody());
                return;
            }

            byte[] plainBytes = capturedResponse.getCapturedBody();
            if (logPlaintext && log.isTraceEnabled()) {
                log.trace("[PLAINTEXT] response body before encryption: requestId={} body={}",
                        shieldContext.getRequestId(), new String(plainBytes, StandardCharsets.UTF_8));
            }
            byte[] responseIv = new byte[12];
            secureRandom.nextBytes(responseIv);
            byte[] cipherBytes = cryptoEngine.encrypt(plainBytes, shieldContext.getResponseKey(), responseIv);
            String encodedBytes = Base64.getUrlEncoder().withoutPadding().encodeToString(cipherBytes);
            String capturedContentType = capturedResponse.getCapturedContentType();
            if(capturedContentType == null) {
                throw new IllegalStateException("Null ContentType");
            }

            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.ENCRYPTION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.SUCCESS);
            response.setStatus(capturedResponse.getStatus());
            response.setContentType(ShieldHeaders.NS_CONTENT_TYPE);
            response.setHeader(ShieldHeaders.IV, Base64.getUrlEncoder().withoutPadding().encodeToString(responseIv));
            response.setHeader(ShieldHeaders.VERSION, ShieldHeaders.CURRENT_VERSION);
            response.setHeader(ShieldHeaders.ALG, ShieldHeaders.ALG_VALUE_NS1);
            response.setHeader(ShieldHeaders.KEY_ID, shieldContext.getKeyId());
            response.setHeader(ShieldHeaders.CTY, capturedContentType);
            response.getOutputStream().write(encodedBytes.getBytes(StandardCharsets.UTF_8));
            response.getOutputStream().flush();
            return;
        } catch (ShieldCryptoException e) {
            log.error("encryption failed: requestId={}", shieldContext.getRequestId(), e);
            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.ENCRYPTION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.INTERNAL_ERROR);
            FilterErrorWriter.write(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "ENCRYPTION_FAILED");
            return;
        } catch (Exception e) {
            log.error("unexpected error during encryption: requestId={}", shieldContext.getRequestId(), e);
            request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.ENCRYPTION_FILTER);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.INTERNAL_ERROR);
            FilterErrorWriter.write(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "ENCRYPTION_ERROR");
            return;
        }
    }
}
