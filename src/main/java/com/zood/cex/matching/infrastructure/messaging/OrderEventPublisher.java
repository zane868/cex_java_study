package com.zood.cex.matching.infrastructure.messaging;

import com.zood.cex.matching.vo.OrderEvent;

public interface OrderEventPublisher extends AutoCloseable {
    void publish(OrderEvent event);

    static OrderEventPublisher noop() {
        return event -> {
        };
    }

    @Override
    default void close() {
    }
}
