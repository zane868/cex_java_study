package com.zood.cex.matching.vo;

import com.zood.cex.matching.domain.OpenOrder;
import com.zood.cex.matching.domain.OrderStatus;
import com.zood.cex.matching.domain.OrderTimeInForce;
import com.zood.cex.matching.domain.OrderType;
import com.zood.cex.matching.domain.Side;

import java.math.BigDecimal;
import java.time.Instant;

public record OpenOrderView(
        long orderId,
        String clientOrderId,
        String userId,
        String symbol,
        String baseAsset,
        String quoteAsset,
        Side side,
        OrderType type,
        OrderTimeInForce timeInForce,
        OrderStatus status,
        BigDecimal price,
        BigDecimal originalQuantity,
        BigDecimal filledQuantity,
        BigDecimal remainingQuantity,
        String lockedAsset,
        BigDecimal lockedAmount,
        Instant createdAt,
        Instant updatedAt
) {
    public static OpenOrderView from(OpenOrder order) {
        return new OpenOrderView(
                order.orderId(),
                order.clientOrderId(),
                order.userId(),
                order.symbol(),
                order.baseAsset(),
                order.quoteAsset(),
                order.side(),
                order.type(),
                order.timeInForce(),
                order.status(),
                order.price(),
                order.originalQuantity(),
                order.filledQuantity(),
                order.remainingQuantity(),
                order.lockedAsset(),
                order.lockedAmount(),
                order.createdAt(),
                order.updatedAt()
        );
    }
}
