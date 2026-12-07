package com.rhl.common.messaging;

import com.rhl.common.logging.MdcKeys;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.MDC;
import org.springframework.kafka.listener.RecordInterceptor;

import java.nio.charset.StandardCharsets;

/**
 * Puts the record's {@code correlationId}, {@code eventId} and {@code eventType} headers (set by
 * the outbox relay and the direct publishers) in the MDC while a listener handles it, so every
 * consumer logs them without doing it by hand.
 */
public class MdcRecordInterceptor implements RecordInterceptor<Object, Object> {

    private static final String[][] HEADER_TO_MDC = {
            {EventHeaders.CORRELATION_ID, MdcKeys.CORRELATION_ID},
            {EventHeaders.EVENT_ID, MdcKeys.EVENT_ID},
            {EventHeaders.EVENT_TYPE, MdcKeys.EVENT_TYPE},
    };

    @Override
    public ConsumerRecord<Object, Object> intercept(ConsumerRecord<Object, Object> record,
                                                    Consumer<Object, Object> consumer) {
        for (String[] mapping : HEADER_TO_MDC) {
            Header header = record.headers().lastHeader(mapping[0]);
            if (header != null && header.value() != null) {
                MDC.put(mapping[1], new String(header.value(), StandardCharsets.UTF_8));
            } else {
                MDC.remove(mapping[1]);
            }
        }
        return record;
    }

    @Override
    public void afterRecord(ConsumerRecord<Object, Object> record, Consumer<Object, Object> consumer) {
        clear();
    }

    @Override
    public void clearThreadState(Consumer<?, ?> consumer) {
        clear();
    }

    private static void clear() {
        for (String[] mapping : HEADER_TO_MDC) {
            MDC.remove(mapping[1]);
        }
    }
}
