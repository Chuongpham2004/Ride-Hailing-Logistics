package com.rhl.common.logging;

import io.micrometer.context.ContextSnapshot;
import io.micrometer.context.ContextSnapshotFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationIdThreadLocalAccessorTest {

    @AfterEach
    void clear() {
        MDC.clear();
    }

    @Test
    void carriesTheCorrelationIdToAnotherThreadAndRestoresIt() throws Exception {
        MDC.put(MdcKeys.CORRELATION_ID, "corr-1");
        ContextSnapshot snapshot = ContextSnapshotFactory.builder().build().captureAll();

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            String seen = CompletableFuture.supplyAsync(() -> {
                try (ContextSnapshot.Scope scope = snapshot.setThreadLocals()) {
                    return MDC.get(MdcKeys.CORRELATION_ID);
                }
            }, executor).get();
            String after = CompletableFuture.supplyAsync(() -> MDC.get(MdcKeys.CORRELATION_ID), executor).get();

            assertThat(seen).isEqualTo("corr-1");
            assertThat(after).isNull();
        }
    }
}
