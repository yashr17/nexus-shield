package com.nexus.shield.core.filter;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.common.ShieldOutcome;
import com.nexus.shield.core.config.ShieldProperties;
import com.nexus.shield.crypto.HmacSigner;

import jakarta.servlet.ServletException;

public class SignatureVerificationFilterTest {

    private static final byte[] REQUEST_KEY = new byte[32];
    private static final byte[] CIPHER_BYTES = "encrypted-body".getBytes(StandardCharsets.UTF_8);
    private static final String ENCODED_BODY = Base64.getUrlEncoder().withoutPadding().encodeToString(CIPHER_BYTES);

    private HmacSigner hmacSigner = new HmacSigner();
    private MockHttpServletRequest request = buildRequest();
    private MockHttpServletResponse response = new MockHttpServletResponse();
    private MockFilterChain chain = new MockFilterChain();

    @Test
    public void noShieldContextPassesThrough() throws ServletException, IOException {
        ShieldProperties shieldProperties = new ShieldProperties(true, "opt-in", false, List.of(),
                List.of("/actuator/**"), List.of("NS-1"));
        SignatureVerificationFilter filter = new SignatureVerificationFilter(hmacSigner, shieldProperties);
        request.removeAttribute(ShieldContext.ATTRIBUTE_KEY);
        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());
    }

    @Test
    public void signingDisabledPassesThrough() throws ServletException, IOException {
        ShieldProperties shieldProperties = new ShieldProperties(true, "opt-in", false, List.of(),
                List.of("/actuator/**"), List.of("NS-1"));
        SignatureVerificationFilter filter = new SignatureVerificationFilter(hmacSigner, shieldProperties);
        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());
    }

    @Test
    public void missingSignatureHeaderReturns400WhenSigningEnabled() throws ServletException, IOException {
        ShieldProperties shieldProperties = new ShieldProperties(true, "opt-in", true, List.of(),
                List.of("/actuator/**"), List.of("NS-1"));
        SignatureVerificationFilter filter = new SignatureVerificationFilter(hmacSigner, shieldProperties);
        request.removeHeader("X-Shield-Sig");
        filter.doFilter(request, response, chain);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        assertEquals(ShieldOutcome.INVALID_SIGNATURE, request.getAttribute(ShieldContext.OUTCOME_KEY));
    }

    @Test
    public void validSignatureCallsChain() throws ServletException, IOException {
        ShieldProperties shieldProperties = new ShieldProperties(true, "opt-in", true, List.of(),
                List.of("/actuator/**"), List.of("NS-1"));
        SignatureVerificationFilter filter = new SignatureVerificationFilter(hmacSigner, shieldProperties);
        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());

        ShieldContext context = (ShieldContext) request.getAttribute(ShieldContext.ATTRIBUTE_KEY);
        assertArrayEquals(CIPHER_BYTES, context.getCipherBody());
    }

    @Test
    public void invalidSignatureReturns400() throws ServletException, IOException {
        ShieldProperties shieldProperties = new ShieldProperties(true, "opt-in", true, List.of(),
                List.of("/actuator/**"), List.of("NS-1"));
        SignatureVerificationFilter filter = new SignatureVerificationFilter(hmacSigner, shieldProperties);

        byte[] wrongKey = new byte[32];
        wrongKey[0] = 1;
        byte[] badSig = new HmacSigner().sign(wrongKey, CIPHER_BYTES);
        request.removeHeader("X-Shield-Sig");
        request.addHeader("X-Shield-Sig",
                Base64.getUrlEncoder().withoutPadding().encodeToString(badSig));

        filter.doFilter(request, response, chain);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());

        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.INVALID_SIGNATURE, outcome);
    }

    @Test
    public void malformedSignatureReturns400() throws ServletException, IOException {
        ShieldProperties shieldProperties = new ShieldProperties(true, "opt-in", true, List.of(),
                List.of("/actuator/**"), List.of("NS-1"));
        SignatureVerificationFilter filter = new SignatureVerificationFilter(hmacSigner, shieldProperties);
        request.removeHeader("X-Shield-Sig");
        request.addHeader("X-Shield-Sig", "!!!bad!!!");
        filter.doFilter(request, response, chain);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());

        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.INVALID_SIGNATURE, outcome);
    }

    @Test
    public void malformedBodyReturns400() throws ServletException, IOException {
        ShieldProperties shieldProperties = new ShieldProperties(true, "opt-in", true, List.of(),
                List.of("/actuator/**"), List.of("NS-1"));
        SignatureVerificationFilter filter = new SignatureVerificationFilter(hmacSigner, shieldProperties);
        request.setContent("!!!bad!!!".getBytes());
        filter.doFilter(request, response, chain);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());

        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.INVALID_SIGNATURE, outcome);
    }

    private MockHttpServletRequest buildRequest() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        byte[] sig = hmacSigner.sign(REQUEST_KEY, CIPHER_BYTES);
        req.addHeader("X-Shield-Sig", Base64.getUrlEncoder().withoutPadding().encodeToString(sig));

        ShieldContext ctx = new ShieldContext();
        ctx.setRequestKey(REQUEST_KEY);
        req.setAttribute(ShieldContext.ATTRIBUTE_KEY, ctx);
        req.setContent(ENCODED_BODY.getBytes(StandardCharsets.UTF_8));
        return req;
    }
}
