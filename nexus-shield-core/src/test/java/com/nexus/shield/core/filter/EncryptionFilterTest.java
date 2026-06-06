package com.nexus.shield.core.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.common.ShieldCryptoException;
import com.nexus.shield.common.ShieldOutcome;
import com.nexus.shield.crypto.ShieldCryptoEngine;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletResponse;

public class EncryptionFilterTest {

    private static final byte[] CIPHER_BYTES = "encrypted".getBytes(StandardCharsets.UTF_8);

    private ShieldCryptoEngine cryptoEngine = mock(ShieldCryptoEngine.class);
    private EncryptionFilter filter = new EncryptionFilter(cryptoEngine);
    private MockHttpServletRequest request = buildRequest();
    private MockHttpServletResponse response = new MockHttpServletResponse();

    @Test
    public void noShieldContextPassesThrough() throws ServletException, IOException {
        MockFilterChain chain = new MockFilterChain();
        request.removeAttribute(ShieldContext.ATTRIBUTE_KEY);
        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());
    }

    @Test
    public void nonSuccessResponsePassesThroughUnencrypted() throws ServletException, IOException {
        filter.doFilter(request, response, errorChain);
        assertEquals(404, response.getStatus());
        assertNull(response.getHeader("X-Shield-IV"));
        assertEquals("{\"error\":\"not found\"}", response.getContentAsString());
    }

    @Test
    public void successResponseIsEncrypted() throws ServletException, IOException {
        when(cryptoEngine.encrypt(any(), any(), any())).thenReturn(CIPHER_BYTES);
        filter.doFilter(request, response, writingChain);

        assertEquals("application/vnd.nexus-shield", response.getContentType());
        assertNotNull(response.getHeader("X-Shield-IV"));
        assertEquals("1", response.getHeader("X-Shield-Version"));
        assertEquals("NS-1", response.getHeader("X-Shield-Alg"));
        assertEquals("key-1", response.getHeader("X-Shield-Key-Id"));

        String expectedBody = Base64.getUrlEncoder().withoutPadding().encodeToString(CIPHER_BYTES);
        assertEquals(expectedBody, response.getContentAsString());
        assertEquals("application/json", response.getHeader("X-Shield-Content-Type"));
        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.SUCCESS, outcome);
    }

    @Test
    public void encryptionFailureReturns500() throws ServletException, IOException {
        when(cryptoEngine.encrypt(any(), any(), any()))
                .thenThrow(new ShieldCryptoException("encrypt failed", new RuntimeException("cause")));
        filter.doFilter(request, response, writingChain);

        assertEquals(500, response.getStatus());
        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.INTERNAL_ERROR, outcome);
    }

    private MockHttpServletRequest buildRequest() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        ShieldContext ctx = new ShieldContext();
        ctx.setKeyId("key-1");
        ctx.setResponseKey(new byte[32]);
        req.setAttribute(ShieldContext.ATTRIBUTE_KEY, ctx);
        return req;
    }

    FilterChain writingChain = (req, res) -> {
        HttpServletResponse httpRes = (HttpServletResponse) res;
        httpRes.setStatus(200);
        httpRes.setContentType("application/json");
        httpRes.getOutputStream().write("{\"result\":\"ok\"}".getBytes(StandardCharsets.UTF_8));
    };

    FilterChain errorChain = (req, res) -> {
        HttpServletResponse httpRes = (HttpServletResponse) res;
        httpRes.setStatus(404);
        httpRes.getOutputStream().write("{\"error\":\"not found\"}".getBytes(StandardCharsets.UTF_8));
    };

}
