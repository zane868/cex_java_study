package com.zood.cex.matching.marketmaker.dto;

import com.zood.cex.matching.domain.Side;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record ExternalFill(
        long orderId,
        String externalOrderId,
        String marketMakerId,
        String symbol,
        Side userSide,
        BigDecimal price,
        BigDecimal quantity,
        BigDecimal fee,
        String feeAsset,
        Instant filledAt
) {
    public ExternalFill {
        requireText(externalOrderId, "externalOrderId");
        requireText(marketMakerId, "marketMakerId");
        requireText(symbol, "symbol");
        Objects.requireNonNull(userSide, "userSide");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(quantity, "quantity");
        fee = fee == null ? BigDecimal.ZERO : fee;
        filledAt = filledAt == null ? Instant.now() : filledAt;
        symbol = symbol.toUpperCase();
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
