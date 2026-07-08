package com.zood.cex.matching.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record OpenOrder(
        long orderId,
        String clientOrderId,
        String userId,
        String symbol,
        String baseAsset,
        String quoteAsset,
        Side side,
        OrderType type,
        OrderTimeInForce timeInForce,
        BigDecimal price,
        BigDecimal originalQuantity,
        BigDecimal filledQuantity,
        BigDecimal remainingQuantity,
        OrderStatus status,
        Instant createdAt,
        Instant updatedAt
) {
    public OpenOrder {
        requireText(clientOrderId, "clientOrderId");
        requireText(userId, "userId");
        requireText(symbol, "symbol");
        requireText(baseAsset, "baseAsset");
        requireText(quoteAsset, "quoteAsset");
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(timeInForce, "timeInForce");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(originalQuantity, "originalQuantity");
        Objects.requireNonNull(filledQuantity, "filledQuantity");
        Objects.requireNonNull(remainingQuantity, "remainingQuantity");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");

        symbol = symbol.toUpperCase();
        baseAsset = baseAsset.toUpperCase();
        quoteAsset = quoteAsset.toUpperCase();

        if (orderId <= 0) {
            throw new IllegalArgumentException("orderId must be positive");
        }
        if (type != OrderType.LIMIT) {
            throw new IllegalArgumentException("open order must be a limit order");
        }
        if (price.signum() <= 0) {
            throw new IllegalArgumentException("price must be positive");
        }
        if (originalQuantity.signum() <= 0) {
            throw new IllegalArgumentException("originalQuantity must be positive");
        }
        if (filledQuantity.signum() < 0 || remainingQuantity.signum() <= 0) {
            throw new IllegalArgumentException("open order quantities must be non-negative with positive remainder");
        }
        if (originalQuantity.compareTo(filledQuantity.add(remainingQuantity)) != 0) {
            throw new IllegalArgumentException("originalQuantity must equal filledQuantity plus remainingQuantity");
        }
        if (!isRestingStatus(status)) {
            throw new IllegalArgumentException("open order status must be NEW or PARTIALLY_FILLED");
        }
    }

    public BigDecimal lockedAmount() {
        return side == Side.BUY ? price.multiply(remainingQuantity) : remainingQuantity;
    }

    public String lockedAsset() {
        return side == Side.BUY ? quoteAsset : baseAsset;
    }

    public boolean isResting() {
        return isRestingStatus(status) && remainingQuantity.signum() > 0;
    }

    private static boolean isRestingStatus(OrderStatus status) {
        return status == OrderStatus.NEW
                || status == OrderStatus.PARTIALLY_FILLED
                || status == OrderStatus.PARTIALLY_FILLED_INTERNAL
                || status == OrderStatus.PARTIALLY_FILLED_EXTERNAL;
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
