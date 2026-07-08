package com.zood.cex.matching.marketmaker.dto;

import com.zood.cex.matching.domain.Side;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record ExternalQuote(
        String marketMakerId,
        String symbol,
        Side side,
        BigDecimal price,
        BigDecimal quantity,
        long quoteSeq,
        Instant quotedAt,
        Instant expireAt
) {
    public ExternalQuote {
        requireText(marketMakerId, "marketMakerId");
        requireText(symbol, "symbol");
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(quantity, "quantity");
        Objects.requireNonNull(quotedAt, "quotedAt");
        Objects.requireNonNull(expireAt, "expireAt");
        symbol = symbol.toUpperCase();
        if (price.signum() <= 0 || quantity.signum() <= 0) {
            throw new IllegalArgumentException("quote price and quantity must be positive");
        }
        if (quoteSeq <= 0) {
            throw new IllegalArgumentException("quoteSeq must be positive");
        }
    }

    public boolean isExpired(Instant now) {
        return !expireAt.isAfter(now);
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
