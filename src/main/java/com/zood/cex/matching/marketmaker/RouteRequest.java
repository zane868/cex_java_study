package com.zood.cex.matching.marketmaker;

import com.zood.cex.matching.domain.Order;
import com.zood.cex.matching.domain.OrderType;
import com.zood.cex.matching.domain.Side;

import java.math.BigDecimal;

public record RouteRequest(
        String symbol,
        Side userSide,
        BigDecimal limitPrice,
        BigDecimal remainingQuantity,
        OrderType orderType,
        long orderId,
        String userId
) {
    public static RouteRequest from(Order order) {
        return new RouteRequest(
                order.symbol(),
                order.side(),
                order.price(),
                order.remainingQuantity(),
                order.type(),
                order.orderId(),
                order.userId()
        );
    }
}
