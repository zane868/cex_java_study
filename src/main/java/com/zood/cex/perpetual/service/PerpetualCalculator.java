package com.zood.cex.perpetual.service;

import com.zood.cex.perpetual.domain.PositionSide;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class PerpetualCalculator {
    public static final int MONEY_SCALE = 18;

    private PerpetualCalculator() {
    }

    public static BigDecimal notional(BigDecimal price, BigDecimal quantity) {
        return positive(price, "price").multiply(positive(quantity, "quantity"));
    }

    public static BigDecimal initialMargin(BigDecimal price, BigDecimal quantity, int leverage) {
        if (leverage <= 0) {
            throw new IllegalArgumentException("leverage must be positive");
        }
        return notional(price, quantity)
                .divide(BigDecimal.valueOf(leverage), MONEY_SCALE, RoundingMode.UP);
    }

    public static BigDecimal fee(
            BigDecimal price,
            BigDecimal quantity,
            BigDecimal feeRate
    ) {
        if (feeRate == null || feeRate.signum() < 0) {
            throw new IllegalArgumentException("feeRate must not be negative");
        }
        return notional(price, quantity).multiply(feeRate).setScale(MONEY_SCALE, RoundingMode.UP);
    }

    public static BigDecimal unrealizedPnl(
            PositionSide side,
            BigDecimal entryPrice,
            BigDecimal markPrice,
            BigDecimal quantity
    ) {
        BigDecimal priceDelta = side == PositionSide.LONG
                ? markPrice.subtract(entryPrice)
                : entryPrice.subtract(markPrice);
        return priceDelta.multiply(quantity);
    }

    public static BigDecimal realizedPnl(
            PositionSide side,
            BigDecimal entryPrice,
            BigDecimal exitPrice,
            BigDecimal quantity
    ) {
        return unrealizedPnl(side, entryPrice, exitPrice, quantity);
    }

    public static BigDecimal liquidationPrice(
            PositionSide side,
            BigDecimal entryPrice,
            BigDecimal leverage,
            BigDecimal maintenanceMarginRate
    ) {
        positive(entryPrice, "entryPrice");
        positive(leverage, "leverage");
        if (maintenanceMarginRate == null
                || maintenanceMarginRate.signum() <= 0
                || maintenanceMarginRate.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("maintenanceMarginRate must be between 0 and 1");
        }
        BigDecimal inverseLeverage = BigDecimal.ONE.divide(leverage, MONEY_SCALE, RoundingMode.HALF_UP);
        return switch (side) {
            case LONG -> entryPrice.multiply(BigDecimal.ONE.subtract(inverseLeverage))
                    .divide(BigDecimal.ONE.subtract(maintenanceMarginRate), MONEY_SCALE, RoundingMode.HALF_UP)
                    .max(BigDecimal.ZERO);
            case SHORT -> entryPrice.multiply(BigDecimal.ONE.add(inverseLeverage))
                    .divide(BigDecimal.ONE.add(maintenanceMarginRate), MONEY_SCALE, RoundingMode.HALF_UP);
        };
    }

    public static boolean shouldLiquidate(
            PositionSide side,
            BigDecimal entryPrice,
            BigDecimal markPrice,
            BigDecimal quantity,
            BigDecimal isolatedMargin,
            BigDecimal maintenanceMarginRate
    ) {
        BigDecimal positionEquity = isolatedMargin.add(unrealizedPnl(side, entryPrice, markPrice, quantity));
        BigDecimal maintenanceMargin = notional(markPrice, quantity).multiply(maintenanceMarginRate);
        return positionEquity.compareTo(maintenanceMargin) <= 0;
    }

    private static BigDecimal positive(BigDecimal value, String field) {
        if (value == null || value.signum() <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return value;
    }
}
