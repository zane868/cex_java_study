package com.zood.cex.matching.vo;

import com.zood.cex.matching.domain.OrderType;
import com.zood.cex.matching.domain.OrderTimeInForce;
import com.zood.cex.matching.domain.Side;

import java.math.BigDecimal;
import java.util.Objects;

public record OrderRequest(
        String clientOrderId,
        String userId,
        String symbol,
        Side side,
        OrderType type,
        OrderTimeInForce timeInForce,
        BigDecimal price,
        BigDecimal quantity,
        Boolean allowExternalLiquidity
) {
    public OrderRequest {
        requireText(clientOrderId, "clientOrderId");
        requireText(userId, "userId");
        requireText(symbol, "symbol");
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(type, "type");
        timeInForce = timeInForce == null ? defaultTimeInForce(type) : timeInForce;
        allowExternalLiquidity = allowExternalLiquidity == null ? defaultAllowExternalLiquidity(type, timeInForce) : allowExternalLiquidity;
        Objects.requireNonNull(quantity, "quantity");

        symbol = symbol.toUpperCase();

        if (quantity.signum() <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
        if (type == OrderType.LIMIT) {
            Objects.requireNonNull(price, "price");
            if (price.signum() <= 0) {
                throw new IllegalArgumentException("limit price must be positive");
            }
        }
        if (type == OrderType.MARKET && price != null) {
            throw new IllegalArgumentException("market order price must be null");
        }
        if (type == OrderType.MARKET && timeInForce == OrderTimeInForce.POST_ONLY) {
            throw new IllegalArgumentException("market order cannot be post-only");
        }
    }

    public static OrderRequest limitBuy(String clientOrderId, String userId, String symbol, BigDecimal price, BigDecimal quantity) {
        return limitBuy(clientOrderId, userId, symbol, price, quantity, OrderTimeInForce.GTC);
    }

    public static OrderRequest limitBuy(
            String clientOrderId,
            String userId,
            String symbol,
            BigDecimal price,
            BigDecimal quantity,
            OrderTimeInForce timeInForce
    ) {
        return new OrderRequest(clientOrderId, userId, symbol, Side.BUY, OrderType.LIMIT, timeInForce, price, quantity, false);
    }

    public static OrderRequest limitSell(String clientOrderId, String userId, String symbol, BigDecimal price, BigDecimal quantity) {
        return limitSell(clientOrderId, userId, symbol, price, quantity, OrderTimeInForce.GTC);
    }

    public static OrderRequest limitSell(
            String clientOrderId,
            String userId,
            String symbol,
            BigDecimal price,
            BigDecimal quantity,
            OrderTimeInForce timeInForce
    ) {
        return new OrderRequest(clientOrderId, userId, symbol, Side.SELL, OrderType.LIMIT, timeInForce, price, quantity, false);
    }

    public static OrderRequest marketBuy(String clientOrderId, String userId, String symbol, BigDecimal quantity) {
        return new OrderRequest(clientOrderId, userId, symbol, Side.BUY, OrderType.MARKET, OrderTimeInForce.IOC, null, quantity, true);
    }

    public static OrderRequest marketSell(String clientOrderId, String userId, String symbol, BigDecimal quantity) {
        return new OrderRequest(clientOrderId, userId, symbol, Side.SELL, OrderType.MARKET, OrderTimeInForce.IOC, null, quantity, true);
    }

    public OrderRequest withoutExternalLiquidity() {
        return new OrderRequest(clientOrderId, userId, symbol, side, type, timeInForce, price, quantity, false);
    }

    public OrderRequest withExternalLiquidity() {
        return new OrderRequest(clientOrderId, userId, symbol, side, type, timeInForce, price, quantity, true);
    }

    private static OrderTimeInForce defaultTimeInForce(OrderType type) {
        return type == OrderType.LIMIT ? OrderTimeInForce.GTC : OrderTimeInForce.IOC;
    }

    private static boolean defaultAllowExternalLiquidity(OrderType type, OrderTimeInForce timeInForce) {
        return type == OrderType.MARKET || timeInForce == OrderTimeInForce.IOC || timeInForce == OrderTimeInForce.FOK;
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
