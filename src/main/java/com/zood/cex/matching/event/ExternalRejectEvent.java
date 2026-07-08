package com.zood.cex.matching.event;

import com.zood.cex.matching.marketmaker.MarketMakerExecution;

import java.time.Instant;

public record ExternalRejectEvent(
        String eventId,
        long orderId,
        String marketMakerId,
        String clientRequestId,
        String rejectCode,
        String rejectReason,
        Instant occurredAt
) {
    public static ExternalRejectEvent from(MarketMakerExecution execution) {
        return new ExternalRejectEvent(
                "external-reject-" + execution.request().clientRequestId(),
                execution.request().orderId(),
                execution.request().marketMakerId(),
                execution.request().clientRequestId(),
                execution.response().rejectCode(),
                execution.response().rejectReason(),
                execution.response().respondedAt()
        );
    }
}
