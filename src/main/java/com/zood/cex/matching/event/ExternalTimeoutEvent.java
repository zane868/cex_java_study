package com.zood.cex.matching.event;

import com.zood.cex.matching.marketmaker.MarketMakerExecution;

import java.time.Instant;

public record ExternalTimeoutEvent(
        String eventId,
        long orderId,
        String marketMakerId,
        String clientRequestId,
        long timeoutMs,
        Instant occurredAt
) {
    public static ExternalTimeoutEvent from(MarketMakerExecution execution, long timeoutMs) {
        return new ExternalTimeoutEvent(
                "external-timeout-" + execution.request().clientRequestId(),
                execution.request().orderId(),
                execution.request().marketMakerId(),
                execution.request().clientRequestId(),
                timeoutMs,
                execution.response().respondedAt()
        );
    }
}
