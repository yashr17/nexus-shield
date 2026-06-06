package com.nexus.shield.common;

import java.time.Instant;

/**
 * Immutable record capturing the audit state of a single shielded request.
 * Built by {@code AuditFilter} at the end of every request and dispatched asynchronously
 * to all registered {@link AuditSink} implementations via {@code AuditDispatcher}.
 *
 * @param timestamp      when the request was received
 * @param latencyMs      total shield-processing latency in milliseconds
 * @param path           request URI path
 * @param method         HTTP method (GET, POST, etc.)
 * @param clientFp       client fingerprint derived from the client public key hash, or {@code null} if unavailable
 * @param keyId          the key identifier resolved for this request
 * @param requestId      unique identifier for this request (from {@link ShieldContext})
 * @param algorithmId    algorithm negotiated for this request (e.g. {@code NS-1})
 * @param encrypted      {@code true} if the request body was encrypted
 * @param filterStage    last filter stage that acted on this request
 * @param outcome        result of shield processing
 * @param httpStatus     final HTTP status code written to the response
 * @param exceptionType  simple class name of any exception thrown, or {@code null} on success
 */
public record AuditEvent(
        Instant timestamp,
        Long latencyMs,
        String path,
        String method,
        String clientFp,
        String keyId,
        String requestId,
        String algorithmId,
        Boolean encrypted,
        FilterStage filterStage,
        ShieldOutcome outcome,
        Integer httpStatus,
        String exceptionType) {
}
