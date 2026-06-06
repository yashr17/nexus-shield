package com.nexus.shield.core.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.security.PrivateKey;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.nexus.shield.common.KeyNotFoundException;
import com.nexus.shield.common.KeyProvider;
import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.common.ShieldCryptoException;
import com.nexus.shield.common.ShieldOutcome;
import com.nexus.shield.crypto.ShieldCryptoEngine;

import jakarta.servlet.ServletException;

public class KeyResolutionFilterTest {

    private KeyProvider keyProvider = mock(KeyProvider.class);
    private ShieldCryptoEngine cryptoEngine = mock(ShieldCryptoEngine.class);
    private KeyResolutionFilter filter = new KeyResolutionFilter(keyProvider, cryptoEngine);
    private MockHttpServletRequest request = buildRequest();
    private MockHttpServletResponse response = new MockHttpServletResponse();
    private MockFilterChain chain = new MockFilterChain();

    @Test
    public void noShieldContextPassesThrough() throws ServletException, IOException {
        request.removeAttribute(ShieldContext.ATTRIBUTE_KEY);
        filter.doFilter(request, response, chain);
        assertNotNull(chain.getRequest());
    }

    @Test
    public void malformedSecretReturns400() throws ServletException, IOException {
        request.removeHeader("X-Shield-Secret");
        request.addHeader("X-Shield-Secret", "!!!bad!!!");
        filter.doFilter(request, response, chain);
        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());

        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.MALFORMED_SECRET, outcome);
    }

    @Test
    public void keyNotFoundReturns404() throws ServletException, IOException {
        when(keyProvider.getPrivateKey(any())).thenThrow(new KeyNotFoundException("key-1"));
        filter.doFilter(request, response, chain);
        assertEquals(HttpStatus.NOT_FOUND.value(), response.getStatus());

        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.KEY_NOT_FOUND, outcome);
    }

    @Test
    public void keyProviderUnavailableReturns503() throws ServletException, IOException {
        when(keyProvider.getPrivateKey(any())).thenThrow(new ShieldCryptoException("down", new ClassNotFoundException()));
        filter.doFilter(request, response, chain);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), response.getStatus());

        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.KEY_PROVIDER_UNAVAILABLE, outcome);

        assertEquals("30", response.getHeader("Retry-After"));
    }

    @Test
    public void deriveSessionKeysFailureReturns500_ShieldCryptoException() throws ServletException, IOException {
        doThrow(ShieldCryptoException.class).when(cryptoEngine).deriveSessionKeys(any(), any(), any());
        when(keyProvider.getPrivateKey(any())).thenReturn(mock(PrivateKey.class));
        filter.doFilter(request, response, chain);
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getStatus());

        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.INTERNAL_ERROR, outcome);
    }

    @Test
    public void deriveSessionKeysFailureReturns500_Exception() throws ServletException, IOException {
        doThrow(IllegalStateException.class).when(cryptoEngine).deriveSessionKeys(any(), any(), any());
        when(keyProvider.getPrivateKey(any())).thenReturn(mock(PrivateKey.class));
        filter.doFilter(request, response, chain);
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getStatus());

        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.INTERNAL_ERROR, outcome);
    }

    @Test
    public void happyPathCallsChain() throws ServletException, IOException {
        when(keyProvider.getPrivateKey(any())).thenReturn(mock(PrivateKey.class));
        filter.doFilter(request, response, chain);
        assertNotNull(chain.getRequest());
    }

    private MockHttpServletRequest buildRequest() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("X-Shield-Secret",
                Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]));
        ShieldContext ctx = new ShieldContext();
        ctx.setKeyId("key-1");
        req.setAttribute(ShieldContext.ATTRIBUTE_KEY, ctx);
        return req;
    }
}
