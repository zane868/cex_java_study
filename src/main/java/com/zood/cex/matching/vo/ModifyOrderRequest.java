package com.zood.cex.matching.vo;

import java.math.BigDecimal;
import java.util.Objects;

public record ModifyOrderRequest(
        String userId,
        String symbol,
        long orderId,
        BigDecimal newPrice,
        BigDecimal newQuantity
) {
    public ModifyOrderRequest {
        requireText(userId, "userId");
        requireText(symbol, "symbol");
        Objects.requireNonNull(newPrice, "newPrice");
        Objects.requireNonNull(newQuantity, "newQuantity");

        symbol = symbol.toUpperCase();

        if (orderId <= 0) {
            throw new IllegalArgumentException("orderId must be positive");
        }
        if (newPrice.signum() <= 0) {
            throw new IllegalArgumentException("newPrice must be positive");
        }
        if (newQuantity.signum() <= 0) {
            throw new IllegalArgumentException("newQuantity must be positive");
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
