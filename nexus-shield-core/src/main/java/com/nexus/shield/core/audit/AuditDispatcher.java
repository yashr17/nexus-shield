package com.nexus.shield.core.audit;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.nexus.shield.common.AuditEvent;
import com.nexus.shield.common.AuditSink;

/**
 * Asynchronous dispatcher that delivers {@link AuditEvent} records to all registered
 * {@link AuditSink} implementations without blocking the HTTP request thread.
 *
 * <p>Internally maintains a bounded {@link LinkedBlockingQueue} of capacity {@value #QUEUE_CAPACITY}
 * and two daemon worker threads that drain the queue. If the queue is full, the incoming event is
 * dropped immediately and a {@code WARN} log is emitted — dispatch never blocks the caller.
 * Call {@link #shutdown()} on application stop to interrupt workers and await termination.
 */
public class AuditDispatcher {

    private static final int QUEUE_CAPACITY = 1000;
    private static final int WORKER_THREADS = 2;

    private final AtomicInteger threadCounter = new AtomicInteger();
    private static final Logger log = LoggerFactory.getLogger(AuditDispatcher.class);

    private final List<AuditSink> auditSinks;
    private final BlockingQueue<AuditEvent> queue = new LinkedBlockingQueue<>(QUEUE_CAPACITY);
    private final ExecutorService executor;

    public AuditDispatcher(List<AuditSink> auditSinks) {
        this.auditSinks = List.copyOf(auditSinks);
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "nexus-shield-audit-" + threadCounter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };

        this.executor = Executors.newFixedThreadPool(WORKER_THREADS, factory);
        for (int i = 0; i < WORKER_THREADS; i++) {
            executor.execute(this::workerLoop);
        }
    }

    /**
     * Offers an event to the internal queue without blocking. Drops and logs if the queue is full.
     *
     * @param event the audit event to dispatch; must not be {@code null}
     */
    public void dispatch(AuditEvent event) {
        if (!queue.offer(event)) {
            log.warn("nexus-shield audit queue full, event dropped: requestId={}", event.requestId());
        }
    }

    private void workerLoop() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                AuditEvent event = queue.take();
                for (AuditSink sink : auditSinks) {
                    try {
                        sink.record(event);
                    } catch (Exception e) {
                        log.warn("AuditSink {} failed", sink.getClass().getSimpleName(), e);
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    /**
     * Initiates an orderly shutdown by interrupting all worker threads and waiting up to 5 seconds
     * for them to terminate. In-flight events being processed are completed; queued-but-unprocessed
     * events are discarded.
     */
    public void shutdown() {
        executor.shutdownNow();
        try {
            executor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
