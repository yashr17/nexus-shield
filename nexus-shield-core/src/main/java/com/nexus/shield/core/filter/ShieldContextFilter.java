package com.nexus.shield.core.filter;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.lang.NonNull;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.HandlerMapping;

import com.nexus.shield.common.FilterStage;
import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.core.bypass.ShieldBypassRegistry;
import com.nexus.shield.common.ShieldHeaders;
import com.nexus.shield.common.ShieldOutcome;
import com.nexus.shield.core.annotation.Shielded;
import com.nexus.shield.core.annotation.Unshielded;
import com.nexus.shield.core.config.ShieldProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Outermost filter in the nexus-shield chain. Responsible for deciding whether a request should be shielded,
 * and if so, validating required headers and populating a {@link ShieldContext} as a servlet attribute.
 *
 * <p>Bypass decision order:
 * <ol>
 *   <li>Shield globally disabled ({@code nexus.shield.enabled=false}) → {@code SHIELD_DISABLED}</li>
 *   <li>Path matches an {@code unshielded-patterns} entry → {@code BYPASS_ACTIVE}</li>
 *   <li>Handler method or class is annotated {@link Unshielded} → {@code BYPASS_ACTIVE}</li>
 *   <li>Handler is annotated {@link Shielded} → proceed</li>
 *   <li>Opt-in mode and no annotation → {@code BYPASS_ACTIVE}</li>
 * </ol>
 * For shielded requests, validates all required {@link ShieldHeaders} and initialises {@link ShieldContext}.
 * Skips error-dispatch requests ({@code shouldNotFilterErrorDispatch = true}).
 */
public class ShieldContextFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ShieldContextFilter.class);

    private static final Set<String> KNOWN_ALGORITHMS = Set.of(
            ShieldHeaders.ALG_VALUE_NS1,
            ShieldHeaders.ALG_VALUE_NS2
    );

    private final ShieldProperties shieldProperties;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();
    private final List<HandlerMapping> handlerMappings;
    private final ShieldBypassRegistry bypassRegistry;

    public ShieldContextFilter(ShieldProperties shieldProperties, List<HandlerMapping> handlerMappings) {
        this(shieldProperties, handlerMappings, null);
    }

    public ShieldContextFilter(ShieldProperties shieldProperties, List<HandlerMapping> handlerMappings,
            ShieldBypassRegistry bypassRegistry) {
        this.shieldProperties = shieldProperties;
        this.handlerMappings = handlerMappings;
        this.bypassRegistry = bypassRegistry;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {

        Instant requestReceivedAt = Instant.now();
        request.setAttribute(ShieldContext.FILTER_STAGE_KEY, FilterStage.SHIELD_CONTEXT_FILTER);

        // If Shield is disabled, skip the filter
        if (!shieldProperties.enabled()) {
            log.debug("shield disabled, bypassing: path={}", request.getRequestURI());
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.SHIELD_DISABLED);
            chain.doFilter(request, response);
            return;
        }

        // Check if the request path matches any unshielded patterns
        String path = request.getRequestURI();
        if (matchesAny(path, shieldProperties.unshieldedPatterns())) {
            log.debug("unshielded pattern match, bypassing: path={}", path);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.BYPASS_ACTIVE);
            chain.doFilter(request, response);
            return;
        }

        // Check runtime bypass registry (actuator-added TTL bypasses)
        if (bypassRegistry != null && bypassRegistry.isBypassed(path)) {
            log.warn("runtime bypass active, bypassing: path={}", path);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.BYPASS_ACTIVE);
            chain.doFilter(request, response);
            return;
        }

        // Check if the request path matches any shielded patterns
        boolean isShielded = matchesAny(path, shieldProperties.shieldedPatterns());

        if (!isShielded) {
            HandlerMethod handler = resolveHandlerMethod(request);
            if (handler != null) {
                if (hasAnnotation(handler, Unshielded.class)) {
                    log.debug("@Unshielded endpoint, bypassing: path={}", path);
                    request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.BYPASS_ACTIVE);
                    chain.doFilter(request, response);
                    return;
                }

                if (hasAnnotation(handler, Shielded.class)) {
                    isShielded = true;
                }
            }
        }

        // If the request is not shielded and default mode is opt-in, skip the filter
        if (!isShielded && shieldProperties.defaultMode().equals(ShieldProperties.DEFAULT_MODE_OPT_IN)) {
            log.debug("opt-in mode, no shield annotation, bypassing: path={}", path);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.BYPASS_ACTIVE);
            chain.doFilter(request, response);
            return;
        }

        try {
            // Initialize ShieldContext for the current request
            if (initializeShieldContext(request, requestReceivedAt)) {
                // Proceed with the filter chain
                chain.doFilter(request, response);
            } else {
                ShieldOutcome outcome = (ShieldOutcome) request.getAttribute(ShieldContext.OUTCOME_KEY);
                String code = outcome != null ? outcome.name() : "MISSING_SHIELD_HEADERS";
                log.warn("shield context init failed [{}]: path={}", code, path);
                FilterErrorWriter.write(response, HttpServletResponse.SC_BAD_REQUEST, code);
                return; // don't call chain.doFilter()
            }
        } finally {
            // Clean up ShieldContext after the request is processed
            // request.removeAttribute(ShieldContext.ATTRIBUTE_KEY);
        }
    }

    private boolean initializeShieldContext(HttpServletRequest request, Instant requestReceivedAt) {
        String version = request.getHeader(ShieldHeaders.VERSION);
        String algorithm = request.getHeader(ShieldHeaders.ALG);
        String keyId = request.getHeader(ShieldHeaders.KEY_ID);
        String requestIv = request.getHeader(ShieldHeaders.IV);
        String secret = request.getHeader(ShieldHeaders.SECRET);
        String expContentType = request.getHeader(ShieldHeaders.CTY);
        String contentType = request.getContentType();

        // Validate required headers
        if (version == null || algorithm == null || keyId == null || requestIv == null || secret == null
                || expContentType == null || contentType == null || !contentType.startsWith(ShieldHeaders.NS_CONTENT_TYPE)) {
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.MISSING_SHIELD_HEADERS);
            return false;
        }

        // Validate algorithm suite
        if (!KNOWN_ALGORITHMS.contains(algorithm)) {
            log.warn("unsupported algorithm: alg={}", algorithm);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.UNSUPPORTED_ALGORITHM);
            return false;
        }
        if (!shieldProperties.allowedAlgorithms().contains(algorithm)) {
            log.warn("algorithm not permitted by server config: alg={}", algorithm);
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.ALGORITHM_NOT_PERMITTED);
            return false;
        }

        ShieldContext shieldContext = new ShieldContext();
        // Generate a unique request ID for tracing
        String requestId = UUID.randomUUID().toString();
        shieldContext.setRequestId(requestId);
        shieldContext.setVersion(version);
        shieldContext.setAlgorithm(algorithm);
        shieldContext.setKeyId(keyId);
        shieldContext.setRequestReceivedAt(requestReceivedAt);
        shieldContext.setContentType(expContentType);

        byte[] iv;
        try {
            iv = Base64.getUrlDecoder().decode(requestIv);
        } catch (IllegalArgumentException e) {
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.MALFORMED_IV);
            return false;
        }
        if (iv.length != 12) {
            request.setAttribute(ShieldContext.OUTCOME_KEY, ShieldOutcome.MALFORMED_IV);
            return false; // IV must be 12 bytes for AES-GCM
        }

        shieldContext.setRequestIv(iv);

        // Store the ShieldContext in the request attributes for later use
        request.setAttribute(ShieldContext.ATTRIBUTE_KEY, shieldContext);
        log.debug("shield context initialized: requestId={} keyId={}", shieldContext.getRequestId(), keyId);
        return true;
    }

    private boolean matchesAny(@NonNull String path, List<String> patterns) {
        for (String pattern : patterns) {
            if (pathMatcher.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    private HandlerMethod resolveHandlerMethod(HttpServletRequest request) {
        for (HandlerMapping mapping : handlerMappings) {
            try {
                HandlerExecutionChain handlerExecutionChain = mapping.getHandler(request);
                if (handlerExecutionChain != null &&
                        handlerExecutionChain.getHandler() instanceof HandlerMethod handlerMethod) {
                    return handlerMethod;
                }

            } catch (Exception ignored) {
            }
        }

        return null;
    }

    private <A extends Annotation> boolean hasAnnotation(HandlerMethod handler, Class<A> annotationType) {
        return AnnotationUtils.findAnnotation(handler.getMethod(), annotationType) != null
                || AnnotationUtils.findAnnotation(handler.getBeanType(), annotationType) != null;
    }
}
