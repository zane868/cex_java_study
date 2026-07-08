package com.zood.cex.matching.vo;

import com.zood.cex.matching.domain.Order;
import com.zood.cex.matching.domain.OrderEventType;
import com.zood.cex.matching.domain.OrderStatus;
import com.zood.cex.matching.domain.OrderType;
import com.zood.cex.matching.domain.Side;
import com.zood.cex.matching.domain.Trade;

import java.math.BigDecimal;
import java.time.Instant;

public record OrderEvent(
        OrderEventType type,
        String symbol,
        Long orderId,
        Long tradeId,
        Long takerOrderId,
        Long makerOrderId,
        String clientOrderId,
        String userId,
        Side side,
        OrderType orderType,
        OrderStatus status,
        BigDecimal price,
        BigDecimal quantity,
        BigDecimal remainingQuantity,
        Instant occurredAt
) {
    public static OrderEvent orderAccepted(Order order) {
        return fromOrder(OrderEventType.ORDER_ACCEPTED, order);
    }

    public static OrderEvent orderCanceled(Order order) {
        return fromOrder(OrderEventType.ORDER_CANCELED, order);
    }

    public static OrderEvent tradeExecuted(Trade trade) {
        return new OrderEvent(
                OrderEventType.TRADE_EXECUTED,
                trade.symbol(),
                null,
                trade.tradeId(),
                trade.takerOrderId(),
                trade.makerOrderId(),
                null,
                null,
                trade.takerSide(),
                null,
                null,
                trade.price(),
                trade.quantity(),
                null,
                trade.tradedAt()
        );
    }

    public String eventKey() {
        if (tradeId != null) {
            return symbol + ":trade:" + tradeId;
        }
        return symbol + ":order:" + orderId + ":" + type;
    }

    public String toJson() {
        return "{"
                + json("type", type.name()) + ","
                + json("symbol", symbol) + ","
                + json("orderId", orderId) + ","
                + json("tradeId", tradeId) + ","
                + json("takerOrderId", takerOrderId) + ","
                + json("makerOrderId", makerOrderId) + ","
                + json("clientOrderId", clientOrderId) + ","
                + json("userId", userId) + ","
                + json("side", side == null ? null : side.name()) + ","
                + json("orderType", orderType == null ? null : orderType.name()) + ","
                + json("status", status == null ? null : status.name()) + ","
                + json("price", price) + ","
                + json("quantity", quantity) + ","
                + json("remainingQuantity", remainingQuantity) + ","
                + json("occurredAt", occurredAt.toString())
                + "}";
    }

    private static OrderEvent fromOrder(OrderEventType type, Order order) {
        return new OrderEvent(
                type,
                order.symbol(),
                order.orderId(),
                null,
                null,
                null,
                order.clientOrderId(),
                order.userId(),
                order.side(),
                order.type(),
                order.status(),
                order.price(),
                order.quantity(),
                order.remainingQuantity(),
                Instant.now()
        );
    }

    private static String json(String name, String value) {
        if (value == null) {
            return quote(name) + ":null";
        }
        return quote(name) + ":" + quote(value);
    }

    private static String json(String name, Number value) {
        if (value == null) {
            return quote(name) + ":null";
        }
        return quote(name) + ":" + value;
    }

    private static String json(String name, BigDecimal value) {
        if (value == null) {
            return quote(name) + ":null";
        }
        return quote(name) + ":" + quote(value.toPlainString());
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
