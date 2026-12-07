package com.rhl.common.logging;

/**
 * MDC keys the services set themselves. {@code traceId} and {@code spanId} are set by Micrometer
 * Tracing.
 */
public final class MdcKeys {

    /** Business correlation ID (COM-004); the same value travels in X-Correlation-Id and the event envelope. */
    public static final String CORRELATION_ID = "correlationId";
    /** {@code eventId} of the Kafka record being consumed. */
    public static final String EVENT_ID = "eventId";
    /** {@code eventType} of the Kafka record being consumed. */
    public static final String EVENT_TYPE = "eventType";

    private MdcKeys() {
    }
}
