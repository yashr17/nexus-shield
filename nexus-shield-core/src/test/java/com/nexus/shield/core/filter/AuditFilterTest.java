package com.nexus.shield.core.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.nexus.shield.common.AuditEvent;
import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.common.ShieldOutcome;
import com.nexus.shield.core.audit.AuditDispatcher;
import com.nexus.shield.core.config.ShieldProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;

public class AuditFilterTest {

    private AuditDispatcher dispatcher = mock(AuditDispatcher.class);
    private ShieldProperties props = new ShieldProperties(true, "opt-out", false, List.of(), List.of(), List.of("NS-1"));
    private AuditFilter filter = new AuditFilter(dispatcher, props);
    private MockHttpServletRequest request = new MockHttpServletRequest();
    private MockHttpServletResponse response = new MockHttpServletResponse();
    private MockFilterChain chain = new MockFilterChain();
    private FilterChain throwingChain = (req, res) -> {
        throw new RuntimeException("boom");
    };

    @Test
    public void dispatchCalledOnNormalRequest() throws ServletException, IOException {
        ShieldContext context = new ShieldContext();
        context.setRequestReceivedAt(Instant.now());
        request.setAttribute(ShieldContext.ATTRIBUTE_KEY, context);
        request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.SUCCESS);
        filter.doFilterInternal(request, response, chain);
        ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
        verify(dispatcher).dispatch(captor.capture());
        assertEquals(ShieldOutcome.SUCCESS, captor.getValue().outcome());
    }

    @Test
    public void dispatchCalledWhenNoShieldContext() throws ServletException, IOException {
        filter.doFilterInternal(request, response, chain);
        verify(dispatcher).dispatch(any());
    }

    @Test
    public void dispatchCalledEvenWhenChainThrows() throws ServletException, IOException {
        assertThrows(RuntimeException.class, () -> {
            filter.doFilterInternal(request, response, throwingChain);
        });
        ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
        verify(dispatcher).dispatch(captor.capture());
        assertEquals(RuntimeException.class.getName(), captor.getValue().exceptionType());
    }

    @Test
    public void shieldDisabledOutcomeIsShieldDisabled() throws ServletException, IOException {
        ShieldProperties properties = new ShieldProperties(false, "opt-out", false, List.of(), List.of(), List.of("NS-1"));
        AuditFilter auditFilter = new AuditFilter(dispatcher, properties);
        auditFilter.doFilterInternal(request, response, chain);
        ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
        verify(dispatcher).dispatch(captor.capture());
        assertEquals(ShieldOutcome.SHIELD_DISABLED, captor.getValue().outcome());
    }
}
