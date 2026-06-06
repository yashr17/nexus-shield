package com.nexus.shield.core.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.nexus.shield.common.AuditEvent;
import com.nexus.shield.common.AuditSink;
import com.nexus.shield.common.FilterStage;
import com.nexus.shield.common.ShieldOutcome;

public class AuditDispatcherTest {

    private AuditDispatcher dispatcher;

    @AfterEach
    void shutdown() {
        if (dispatcher != null)
            dispatcher.shutdown();
    }

    @Test
    public void dispatchedEventReachesAllSinks() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(2);
        AuditSink sink1 = event -> latch.countDown();
        AuditSink sink2 = event -> latch.countDown();
        dispatcher = new AuditDispatcher(List.of(sink1, sink2));

        dispatcher.dispatch(buildAuditEvent());

        assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    public void sinkExceptionDoesNotKillWorker() throws InterruptedException {
        AuditSink failingSink = event -> {
            throw new RuntimeException("sink error");
        };
        CountDownLatch latch = new CountDownLatch(1);
        AuditSink healthySink = event -> latch.countDown();

        dispatcher = new AuditDispatcher(List.of(failingSink, healthySink));
        dispatcher.dispatch(buildAuditEvent());

        assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    public void fullQueueDropsWithoutBlocking() {
        AuditSink blockingSink = event -> {
            try {
                Thread.sleep(Long.MAX_VALUE);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        dispatcher = new AuditDispatcher(List.of(blockingSink));

        long start = System.currentTimeMillis();
        for (int i = 0; i < 1010; i++) { // 1000 capacity + 10 overflow
            dispatcher.dispatch(buildAuditEvent());
        }
        long elapsed = System.currentTimeMillis() - start;

        assertThat(elapsed).isLessThan(5000L);
    }

    private AuditEvent buildAuditEvent() {
        return new AuditEvent(
                Instant.now(),
                67L,
                "/test/jdbc-audit-sink",
                "POST",
                null,
                "keyId",
                "reqId",
                "NS-1",
                Boolean.TRUE,
                FilterStage.AUDIT_FILTER,
                ShieldOutcome.SUCCESS,
                200,
                null);
    }
}
