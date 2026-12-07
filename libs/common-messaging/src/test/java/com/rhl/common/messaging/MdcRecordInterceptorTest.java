package com.rhl.common.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class MdcRecordInterceptorTest {

    private final MdcRecordInterceptor interceptor = new MdcRecordInterceptor();

    @AfterEach
    void clear() {
        MDC.clear();
    }

    @Test
    void putsTheEventHeadersInTheMdcWhileTheRecordIsHandled() {
        ConsumerRecord<Object, Object> record = new ConsumerRecord<>("trip.events", 0, 0, "key", "{}");
        record.headers().add(EventHeaders.CORRELATION_ID, "corr-1".getBytes(StandardCharsets.UTF_8));
        record.headers().add(EventHeaders.EVENT_ID, "evt-1".getBytes(StandardCharsets.UTF_8));
        record.headers().add(EventHeaders.EVENT_TYPE, "TripRequested".getBytes(StandardCharsets.UTF_8));

        interceptor.intercept(record, null);

        assertThat(MDC.get("correlationId")).isEqualTo("corr-1");
        assertThat(MDC.get("eventId")).isEqualTo("evt-1");
        assertThat(MDC.get("eventType")).isEqualTo("TripRequested");

        interceptor.afterRecord(record, null);

        assertThat(MDC.get("correlationId")).isNull();
        assertThat(MDC.get("eventId")).isNull();
        assertThat(MDC.get("eventType")).isNull();
    }

    @Test
    void doesNotKeepValuesFromThePreviousRecordWhenHeadersAreMissing() {
        MDC.put("correlationId", "stale");

        interceptor.intercept(new ConsumerRecord<>("trip.events", 0, 1, "key", "{}"), null);

        assertThat(MDC.get("correlationId")).isNull();
    }
}
