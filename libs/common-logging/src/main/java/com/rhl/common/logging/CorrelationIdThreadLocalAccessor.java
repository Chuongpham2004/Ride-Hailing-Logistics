package com.rhl.common.logging;

import io.micrometer.context.ThreadLocalAccessor;
import org.slf4j.MDC;

/**
 * Lets context propagation carry the correlation ID in the MDC: into Reactor operators (the
 * gateway writes it to the Reactor context) and onto executor threads (@Async through
 * ContextPropagatingTaskDecorator). Registered through META-INF/services.
 */
public class CorrelationIdThreadLocalAccessor implements ThreadLocalAccessor<String> {

    @Override
    public Object key() {
        return MdcKeys.CORRELATION_ID;
    }

    @Override
    public String getValue() {
        return MDC.get(MdcKeys.CORRELATION_ID);
    }

    @Override
    public void setValue(String value) {
        MDC.put(MdcKeys.CORRELATION_ID, value);
    }

    @Override
    public void setValue() {
        MDC.remove(MdcKeys.CORRELATION_ID);
    }
}
