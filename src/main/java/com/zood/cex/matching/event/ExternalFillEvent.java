package com.zood.cex.matching.event;

import com.zood.cex.matching.domain.Side;
import com.zood.cex.matching.marketmaker.MarketMakerExecution;

import java.math.BigDecimal;
import java.time.Instant;

public record ExternalFillEvent(
        String eventId,
        long orderId,
        String externalOrderId,
        String marketMakerId,
        String symbol,
        Side side,
        BigDecimal price,
        BigDecimal quantity,
        BigDecimal fee,
        Instant occurredAt
) {
    public static ExternalFillEvent from(MarketMakerExecution execution) {
        return new ExternalFillEvent(
                "external-fill-" + execution.request().clientRequestId(),
                execution.request().orderId(),
                execution.response().externalOrderId(),
                execution.request().marketMakerId(),
                execution.request().symbol(),
                execution.request().userSide(),
                execution.response().fillPrice(),
                execution.response().fillQuantity(),
                execution.response().fee(),
                execution.response().respondedAt()
        );
    }
}
