package com.zood.cex.matching.domain;

import com.zood.cex.matching.vo.OrderRequest;

import java.math.BigDecimal;
import java.time.Instant;

public final class Order {
    private final long orderId;
    private final long sequence;
    private final String clientOrderId;
    private final String userId;
    private final String symbol;
    private final Side side;
    private final OrderType type;
    private final OrderTimeInForce timeInForce;
    private final boolean allowExternalLiquidity;
    private final BigDecimal price;
    private final BigDecimal quantity;
    private final Instant createdAt;
    private BigDecimal remainingQuantity;
    private OrderStatus status;

    Order(long orderId, long sequence, OrderRequest request, Instant createdAt) {
        this.orderId = orderId;
        this.sequence = sequence;
        this.clientOrderId = request.clientOrderId();
        this.userId = request.userId();
        this.symbol = request.symbol();
        this.side = request.side();
        this.type = request.type();
        this.timeInForce = request.timeInForce();
        this.allowExternalLiquidity = request.allowExternalLiquidity();
        this.price = request.price();
        this.quantity = request.quantity();
        this.remainingQuantity = request.quantity();
        this.status = OrderStatus.NEW;
        this.createdAt = createdAt;
    }

    public long orderId() {
        return orderId;
    }

    public long sequence() {
        return sequence;
    }

    public String clientOrderId() {
        return clientOrderId;
    }

    public String userId() {
        return userId;
    }

    public String symbol() {
        return symbol;
    }

    public Side side() {
        return side;
    }

    public OrderType type() {
        return type;
    }

    public OrderTimeInForce timeInForce() {
        return timeInForce;
    }

    public boolean allowExternalLiquidity() {
        return allowExternalLiquidity;
    }

    public BigDecimal price() {
        return price;
    }

    public BigDecimal quantity() {
        return quantity;
    }

    public BigDecimal remainingQuantity() {
        return remainingQuantity;
    }

    public BigDecimal filledQuantity() {
        return quantity.subtract(remainingQuantity);
    }

    public OrderStatus status() {
        return status;
    }

    public Instant createdAt() {
        return createdAt;
    }

    void fill(BigDecimal matchedQuantity) {
        remainingQuantity = remainingQuantity.subtract(matchedQuantity);
        status = remainingQuantity.signum() == 0 ? OrderStatus.FILLED : OrderStatus.PARTIALLY_FILLED;
    }

    void restOnBook() {
        if (remainingQuantity.compareTo(quantity) == 0) {
            status = OrderStatus.NEW;
        } else {
            status = OrderStatus.PARTIALLY_FILLED;
        }
    }

    void routeExternal() {
        status = remainingQuantity.compareTo(quantity) == 0
                ? OrderStatus.ROUTING_EXTERNAL
                : OrderStatus.PARTIALLY_FILLED_INTERNAL;
    }

    public void applyExternalFill(BigDecimal fillQuantity) {
        remainingQuantity = remainingQuantity.subtract(fillQuantity);
        status = remainingQuantity.signum() == 0 ? OrderStatus.FILLED : OrderStatus.PARTIALLY_FILLED_EXTERNAL;
    }

    public void externalRejected() {
        status = OrderStatus.EXTERNAL_REJECTED;
    }

    public void externalTimedOut() {
        status = OrderStatus.EXTERNAL_TIMEOUT;
    }

    void cancel() {
        status = OrderStatus.CANCELED;
    }

    void reject() {
        status = OrderStatus.REJECTED;
    }
}
