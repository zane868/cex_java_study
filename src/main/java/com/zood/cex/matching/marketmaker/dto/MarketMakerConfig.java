package com.zood.cex.matching.marketmaker.dto;

import java.math.BigDecimal;

public record MarketMakerConfig(
        String marketMakerId,
        String name,
        boolean enabled,
        int weight,
        BigDecimal maxOrderQuantity,
        BigDecimal maxDailyNotional,
        long timeoutMs
) {
    public MarketMakerConfig {
        if (marketMakerId == null || marketMakerId.isBlank()) {
            throw new IllegalArgumentException("marketMakerId must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (weight <= 0) {
            throw new IllegalArgumentException("weight must be positive");
        }
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("timeoutMs must be positive");
        }
    }
}
