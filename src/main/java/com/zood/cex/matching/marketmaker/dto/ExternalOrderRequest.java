package com.zood.cex.matching.marketmaker.dto;

import com.zood.cex.matching.domain.Side;

import java.math.BigDecimal;
import java.util.Objects;

public record ExternalOrderRequest(
        String clientRequestId,
        long orderId,
        String userId,
        String symbol,
        String marketMakerId,
        Side userSide,
        BigDecimal price,
        BigDecimal quantity,
        long quoteSeq
) {
    public ExternalOrderRequest {
        requireText(clientRequestId, "clientRequestId");
        requireText(userId, "userId");
        requireText(symbol, "symbol");
        requireText(marketMakerId, "marketMakerId");
        Objects.requireNonNull(userSide, "userSide");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(quantity, "quantity");
        symbol = symbol.toUpperCase();
        if (orderId <= 0) {
            throw new IllegalArgumentException("orderId must be positive");
        }
        if (price.signum() <= 0 || quantity.signum() <= 0) {
            throw new IllegalArgumentException("external order price and quantity must be positive");
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
