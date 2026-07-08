package com.zood.cex.matching.vo;

public record CancelOrderRequest(
        String userId,
        String symbol,
        long orderId
) {
    public CancelOrderRequest {
        requireText(userId, "userId");
        requireText(symbol, "symbol");
        if (orderId <= 0) {
            throw new IllegalArgumentException("orderId must be positive");
        }
        symbol = symbol.toUpperCase();
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
