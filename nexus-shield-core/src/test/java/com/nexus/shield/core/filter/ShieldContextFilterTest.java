package com.nexus.shield.core.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.HandlerMapping;

import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.common.ShieldOutcome;
import com.nexus.shield.core.annotation.Shielded;
import com.nexus.shield.core.annotation.Unshielded;
import com.nexus.shield.core.config.ShieldProperties;

import jakarta.servlet.ServletException;

public class ShieldContextFilterTest {

    private List<HandlerMapping> mappings = new ArrayList<>();
    private MockHttpServletRequest request = getRequest();
    private MockHttpServletResponse response = new MockHttpServletResponse();
    private MockFilterChain chain = new MockFilterChain();
    private ShieldContextFilter filter;

    @Test
    public void shieldDisabledSkipsFilter() throws ServletException, IOException {
        ShieldProperties shieldProperties = new ShieldProperties(false, "opt-out", false, List.of(), List.of(), List.of("NS-1"));
        filter = new ShieldContextFilter(shieldProperties, mappings);
        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());
        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.SHIELD_DISABLED, outcome);
    }

    @Test
    public void unshieldedPatternBypassesFilter() throws ServletException, IOException {
        ShieldProperties shieldProperties = new ShieldProperties(true, "opt-out", false, List.of(),
                List.of("/actuator/**"), List.of("NS-1"));
        request.setRequestURI("/actuator/health");
        filter = new ShieldContextFilter(shieldProperties, mappings);
        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());
        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.BYPASS_ACTIVE, outcome);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "X-Shield-Version",
            "X-Shield-Alg",
            "X-Shield-Key-Id",
            "X-Shield-IV",
            "X-Shield-Secret",
            "X-Shield-Content-Type",
    })
    public void anyMissingShieldHeaderReturns400(String headerName) throws ServletException, IOException {
        ShieldProperties props = new ShieldProperties(true, "opt-out", false, List.of(), List.of(), List.of("NS-1"));
        request.removeHeader(headerName);
        filter = new ShieldContextFilter(props, mappings);
        filter.doFilter(request, response, chain);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        assertEquals(ShieldOutcome.MISSING_SHIELD_HEADERS, request.getAttribute(ShieldContext.OUTCOME_KEY));
    }

    @Test
    public void allHeadersPresentPopulatesShieldContext() throws ServletException, IOException {
        ShieldProperties shieldProperties = new ShieldProperties(true, "opt-out", false, List.of(),
                List.of("/actuator/**"), List.of("NS-1"));
        filter = new ShieldContextFilter(shieldProperties, mappings);
        filter.doFilter(request, response, chain);

        ShieldContext context = (ShieldContext) request.getAttribute(ShieldContext.ATTRIBUTE_KEY);
        assertNotNull(context);
        assertEquals("key-1", context.getKeyId());
        assertEquals("NS-1", context.getAlgorithm());
        assertEquals("1", context.getVersion());
        assertNotNull(chain.getRequest());
    }

    @Test
    public void malformedIvReturns400() throws ServletException, IOException {
        ShieldProperties shieldProperties = new ShieldProperties(true, "opt-out", false, List.of(),
                List.of("/actuator/**"), List.of("NS-1"));
        request.removeHeader("X-Shield-IV");
        request.addHeader("X-Shield-IV", "!!!not-valid-base64!!!");
        filter = new ShieldContextFilter(shieldProperties, mappings);
        filter.doFilter(request, response, chain);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
    }

    @Test
    public void ivWrongLengthReturns400() throws ServletException, IOException {
        ShieldProperties props = new ShieldProperties(true, "opt-out", false, List.of(), List.of(), List.of("NS-1"));
        request.removeHeader("X-Shield-IV");
        // 8 bytes is valid base64url but wrong length
        request.addHeader("X-Shield-IV", Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[8]));
        filter = new ShieldContextFilter(props, mappings);
        filter.doFilter(request, response, chain);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
    }

    @Test
    public void optInModeNoPatternMatchBypassesFilter() throws ServletException, IOException {
        ShieldProperties props = new ShieldProperties(true, "opt-in", false, List.of(), List.of(), List.of("NS-1"));
        filter = new ShieldContextFilter(props, mappings);
        filter.doFilter(request, response, chain);

        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.BYPASS_ACTIVE, outcome);
        assertNotNull(chain.getRequest());
    }

    @Test
    public void wrongContentTypeReturns400() throws ServletException, IOException {
        ShieldProperties props = new ShieldProperties(true, "opt-out", false, List.of(), List.of(), List.of("NS-1"));
        request.setContentType("application/json"); // not application/vnd.nexus-shield
        filter = new ShieldContextFilter(props, mappings);
        filter.doFilter(request, response, chain);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        assertEquals(ShieldOutcome.MISSING_SHIELD_HEADERS, outcome);
    }

    @Test
    public void optInModeShieldedPatternForcesProcessing() throws ServletException, IOException {
        ShieldProperties props = new ShieldProperties(true, "opt-in", false, List.of("/api/**"), List.of(), List.of("NS-1"));
        filter = new ShieldContextFilter(props, mappings);
        filter.doFilter(request, response, chain); // request URI is /api/data — matches /api/**

        ShieldContext context = (ShieldContext) request.getAttribute(ShieldContext.ATTRIBUTE_KEY);
        assertNotNull(context); // ShieldContext was populated — not bypassed
        assertNotNull(chain.getRequest()); // chain continued
    }

    @SuppressWarnings("null")
    private MockHttpServletRequest getRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/data");
        request.setMethod("POST");
        request.setContentType("application/vnd.nexus-shield");
        request.addHeader("X-Shield-Version", "1");
        request.addHeader("X-Shield-Alg", "NS-1");
        request.addHeader("X-Shield-Key-Id", "key-1");
        // 12 random bytes, base64url-encoded (no padding):
        request.addHeader("X-Shield-IV", Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[12]));
        request.addHeader("X-Shield-Secret", Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]));
        request.addHeader("X-Shield-Content-Type", "application/json");
        return request;
    }

    @Test
    public void unshieldedAnnotationBypassesFilter() throws Exception {
        HandlerMethod handler = new HandlerMethod(new TestController(), "unshieldedEndpoint");
        HandlerExecutionChain execChain = new HandlerExecutionChain(handler);
        HandlerMapping mapping = mock(HandlerMapping.class);
        when(mapping.getHandler(any())).thenReturn(execChain);

        // opt-in + no pattern → annotation resolution kicks in
        ShieldProperties props = new ShieldProperties(true, "opt-in", false, List.of(), List.of(), List.of("NS-1"));
        filter = new ShieldContextFilter(props, List.of(mapping));
        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());
        assertEquals(ShieldOutcome.BYPASS_ACTIVE, request.getAttribute(ShieldContext.OUTCOME_KEY));
    }

    @Test
    public void shieldedAnnotationForcesProcessing() throws Exception {
        HandlerMethod handler = new HandlerMethod(new TestController(), "shieldedEndpoint");
        HandlerExecutionChain execChain = new HandlerExecutionChain(handler);
        HandlerMapping mapping = mock(HandlerMapping.class);
        when(mapping.getHandler(any())).thenReturn(execChain);

        ShieldProperties props = new ShieldProperties(true, "opt-in", false, List.of(), List.of(), List.of("NS-1"));
        filter = new ShieldContextFilter(props, List.of(mapping));
        filter.doFilter(request, response, chain);

        assertNotNull(request.getAttribute(ShieldContext.ATTRIBUTE_KEY)); // not bypassed
        assertNotNull(chain.getRequest());
    }

    @Test
    public void unknownAlgorithmReturns400UnsupportedAlgorithm() throws ServletException, IOException {
        ShieldProperties props = new ShieldProperties(true, "opt-out", false, List.of(), List.of(), List.of("NS-1"));
        request.removeHeader("X-Shield-Alg");
        request.addHeader("X-Shield-Alg", "UNKNOWN-99");
        filter = new ShieldContextFilter(props, mappings);
        filter.doFilter(request, response, chain);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        assertEquals(ShieldOutcome.UNSUPPORTED_ALGORITHM, request.getAttribute(ShieldContext.OUTCOME_KEY));
    }

    @Test
    public void knownButNotPermittedAlgorithmReturns400AlgorithmNotPermitted() throws ServletException, IOException {
        // NS-2 is a known algorithm but not in this server's allowed list
        ShieldProperties props = new ShieldProperties(true, "opt-out", false, List.of(), List.of(), List.of("NS-1"));
        request.removeHeader("X-Shield-Alg");
        request.addHeader("X-Shield-Alg", "NS-2");
        filter = new ShieldContextFilter(props, mappings);
        filter.doFilter(request, response, chain);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        assertEquals(ShieldOutcome.ALGORITHM_NOT_PERMITTED, request.getAttribute(ShieldContext.OUTCOME_KEY));
    }

    static class TestController {

        @Unshielded
        public void unshieldedEndpoint() {
        }

        @Shielded
        public void shieldedEndpoint() {
        }
    }
}
