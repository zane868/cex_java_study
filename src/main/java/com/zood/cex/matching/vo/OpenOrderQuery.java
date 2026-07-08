package com.zood.cex.matching.vo;

import com.zood.cex.matching.domain.OrderStatus;
import com.zood.cex.matching.domain.Side;

public record OpenOrderQuery(
        String userId,
        String symbol,
        Side side,
        OrderStatus status,
        int limit,
        int offset
) {
    public OpenOrderQuery {
        if (userId != null && userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        if (symbol != null && symbol.isBlank()) {
            throw new IllegalArgumentException("symbol must not be blank");
        }
        if (limit <= 0 || limit > 200) {
            throw new IllegalArgumentException("limit must be between 1 and 200");
        }
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be non-negative");
        }
        symbol = symbol == null ? null : symbol.toUpperCase();
    }
}
