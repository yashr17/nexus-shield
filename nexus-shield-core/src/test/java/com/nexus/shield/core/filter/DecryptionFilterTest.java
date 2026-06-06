package com.nexus.shield.core.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import com.nexus.shield.core.wrapper.DecryptedRequestWrapper;
import com.nexus.shield.crypto.ShieldCryptoEngine;

import jakarta.servlet.ServletException;

public class DecryptionFilterTest {

    private static final byte[] PLAIN_BYTES = "hello".getBytes(StandardCharsets.UTF_8);
    private static final byte[] CIPHER_BYTES = "fake-cipher".getBytes(StandardCharsets.UTF_8);
    private static final String ENCODED_BODY = Base64.getUrlEncoder().withoutPadding().encodeToString(CIPHER_BYTES);

    private ShieldCryptoEngine cryptoEngine = mock(ShieldCryptoEngine.class);
    private DecryptionFilter filter = new DecryptionFilter(cryptoEngine);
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
    public void decryptsBodyFromStream() throws ServletException, IOException {
        when(cryptoEngine.decrypt(any(), any(), any())).thenReturn(PLAIN_BYTES);
        filter.doFilter(request, response, chain);
        assertNotNull(chain.getRequest());
        assertThat(chain.getRequest()).isInstanceOf(DecryptedRequestWrapper.class);
    }

    @Test
    public void decryptsBodyFromContext() throws ServletException, IOException {
        ShieldContext context = (ShieldContext) request.getAttribute(ShieldContext.ATTRIBUTE_KEY);
        context.setCipherBody(CIPHER_BYTES);
        request.setAttribute(ShieldContext.ATTRIBUTE_KEY, context);
        request.setContent(new byte[0]);

        when(cryptoEngine.decrypt(any(), any(), any())).thenReturn(PLAIN_BYTES);
        filter.doFilter(request, response, chain);
        assertNotNull(chain.getRequest());
        assertArrayEquals(new byte[0], request.getInputStream().readAllBytes());
    }

    @Test
    public void malformedBodyReturns422() throws ServletException, IOException {
        request.setContent("!!!bad!!!".getBytes(StandardCharsets.UTF_8));
        filter.doFilter(request, response, chain);
        
        assertEquals(422, response.getStatus());
        assertEquals(ShieldOutcome.DECRYPTION_FAILED, (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY));
    }

    @Test
    public void decryptionFailureReturns422() throws ServletException, IOException {
        when(cryptoEngine.decrypt(any(), any(), any())).thenThrow(ShieldCryptoException.class);
        filter.doFilter(request, response, chain);
        
        assertEquals(422, response.getStatus());
        assertEquals(ShieldOutcome.DECRYPTION_FAILED, (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY));
    }

    @Test
    public void unknownException500() throws ServletException, IOException {
        when(cryptoEngine.decrypt(any(), any(), any())).thenThrow(new IllegalStateException());
        filter.doFilter(request, response, chain);
        
        assertEquals(500, response.getStatus());
        assertEquals(ShieldOutcome.INTERNAL_ERROR, (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY));
    }

    private MockHttpServletRequest buildRequest() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        ShieldContext ctx = new ShieldContext();
        ctx.setRequestKey(new byte[32]);
        ctx.setRequestIv(new byte[12]);
        req.setAttribute(ShieldContext.ATTRIBUTE_KEY, ctx);
        req.setContent(ENCODED_BODY.getBytes(StandardCharsets.UTF_8));
        return req;
    }

}
