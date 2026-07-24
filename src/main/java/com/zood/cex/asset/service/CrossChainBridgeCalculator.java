package com.zood.cex.asset.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class CrossChainBridgeCalculator {
    private static final int ASSET_SCALE = 6;

    private CrossChainBridgeCalculator() {
    }

    public static Quote quote(
            BigDecimal amount,
            BigDecimal fixedFee,
            BigDecimal feeRate
    ) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        if (amount.scale() > ASSET_SCALE || amount.precision() > 24) {
            throw new IllegalArgumentException("amount supports at most 6 decimal places");
        }
        if (fixedFee == null || fixedFee.signum() < 0) {
            throw new IllegalArgumentException("fixed fee must not be negative");
        }
        if (feeRate == null || feeRate.signum() < 0 || feeRate.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("fee rate must be between 0 and 1");
        }
        BigDecimal normalizedAmount = amount.setScale(ASSET_SCALE, RoundingMode.UNNECESSARY);
        BigDecimal fee = fixedFee
                .add(normalizedAmount.multiply(feeRate))
                .setScale(ASSET_SCALE, RoundingMode.UP);
        BigDecimal receiveAmount = normalizedAmount.subtract(fee).setScale(ASSET_SCALE, RoundingMode.DOWN);
        if (receiveAmount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be greater than the bridge fee");
        }
        return new Quote(normalizedAmount, fee, receiveAmount);
    }

    public record Quote(BigDecimal amount, BigDecimal feeAmount, BigDecimal receiveAmount) {
    }
}
