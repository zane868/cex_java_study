package com.zood.cex.matching.snapshot;

import com.zood.cex.matching.vo.OrderBookSnapshot;

import java.time.Instant;
import java.util.Objects;

public record MatchingSnapshot(
        String symbol,
        long lastSequence,
        OrderBookSnapshot orderBook,
        Instant createdAt
) {
    public MatchingSnapshot {
        requireText(symbol, "symbol");
        if (lastSequence < 0) {
            throw new IllegalArgumentException("lastSequence must be non-negative");
        }
        Objects.requireNonNull(orderBook, "orderBook");
        Objects.requireNonNull(createdAt, "createdAt");
        symbol = symbol.toUpperCase();
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
