package com.nexus.shield.core.filter;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import com.nexus.shield.common.AuditEvent;
import com.nexus.shield.common.FilterStage;
import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.common.ShieldOutcome;
import com.nexus.shield.core.audit.AuditDispatcher;
import com.nexus.shield.core.config.ShieldProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Outermost-in-execution, always-runs filter that emits a structured {@link AuditEvent}
 * for every request, regardless of outcome. Positioned to wrap the entire filter chain
 * so it fires in a {@code finally} block after all other filters have completed.
 *
 * <p>Collects latency, outcome, filter stage, HTTP status, and exception type from request
 * attributes set by upstream filters, then dispatches the event asynchronously via
 * {@link AuditDispatcher}. Never suppresses the original exception; rethrows after audit.
 * Errors during audit dispatch are logged at {@code ERROR} level but do not affect the response.
 */
public class AuditFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AuditFilter.class);

    private final AuditDispatcher auditDispatcher;
    private final ShieldProperties shieldProperties;

    public AuditFilter(AuditDispatcher auditDispatcher, ShieldProperties shieldProperties) {
        this.auditDispatcher = auditDispatcher;
        this.shieldProperties = shieldProperties;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {

        String exceptionType = null;

        try {
            chain.doFilter(request, response);
        } catch (Exception e) {
            exceptionType = e.getClass().getName();
            throw e;
        } finally {
            try {
                ShieldContext context = (ShieldContext) request.getAttribute(ShieldContext.ATTRIBUTE_KEY);
                AuditEvent event = buildAuditEvent(context, request, response, exceptionType);
                auditDispatcher.dispatch(event);
                log.debug("audit dispatched: requestId={} outcome={} latencyMs={}",
                        event.requestId(), event.outcome(), event.latencyMs());
            } catch (Exception auditException) {
                log.error("audit dispatch failed", auditException);
            }
        }
    }

    private AuditEvent buildAuditEvent(ShieldContext context, HttpServletRequest request, HttpServletResponse response,
            String exceptionType) {

        Instant now = Instant.now();
        Long latencyMs = context != null
                ? ChronoUnit.MILLIS.between(context.getRequestReceivedAt(), now)
                : null;
        ShieldOutcome outcome = deriveShieldOutcome(context, request);

        FilterStage filterStage = (FilterStage) request.getAttribute(ShieldContext.FILTER_STAGE_KEY);
        if (filterStage == null)
            filterStage = FilterStage.AUDIT_FILTER;

        boolean encrypted = outcome == ShieldOutcome.SUCCESS;

        return new AuditEvent(
                now,
                latencyMs,
                request.getRequestURI(),
                request.getMethod(),
                null,
                context != null ? context.getKeyId() : null,
                context != null ? context.getRequestId() : null,
                context != null ? context.getAlgorithm() : null,
                encrypted,
                filterStage,
                outcome,
                response.getStatus(),
                exceptionType);
    }

    private ShieldOutcome deriveShieldOutcome(ShieldContext context, HttpServletRequest request) {
        ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
        if (outcome == null) {
            if (!shieldProperties.enabled())
                outcome = ShieldOutcome.SHIELD_DISABLED;
            else if (context == null)
                outcome = ShieldOutcome.BYPASS_ACTIVE;
            else
                outcome = ShieldOutcome.SUCCESS;
        }

        return outcome;
    }

}
