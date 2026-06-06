package com.nexus.shield.common;

/**
 * Consumer of shield audit events. Implementations are called asynchronously by {@code AuditDispatcher}
 * after every request completes. Implementations must be thread-safe and should return quickly;
 * slow or blocking sinks will stall dispatcher worker threads.
 */
public interface AuditSink {

    /**
     * Records a single audit event. Called from a dispatcher worker thread, not the request thread.
     *
     * @param event the event to record; never {@code null}
     */
    void record(AuditEvent event);
}
