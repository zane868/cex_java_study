package com.zood.cex.asset.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CrossChainBridgeCalculatorTest {
    @Test
    void calculatesFixedAndPercentageFees() {
        CrossChainBridgeCalculator.Quote quote = CrossChainBridgeCalculator.quote(
                new BigDecimal("100"),
                new BigDecimal("0.1"),
                new BigDecimal("0.001")
        );

        assertEquals(new BigDecimal("100.000000"), quote.amount());
        assertEquals(new BigDecimal("0.200000"), quote.feeAmount());
        assertEquals(new BigDecimal("99.800000"), quote.receiveAmount());
    }

    @Test
    void roundsFeeUpToAssetPrecision() {
        CrossChainBridgeCalculator.Quote quote = CrossChainBridgeCalculator.quote(
                new BigDecimal("1.000001"),
                BigDecimal.ZERO,
                new BigDecimal("0.001")
        );

        assertEquals(new BigDecimal("0.001001"), quote.feeAmount());
        assertEquals(new BigDecimal("0.999000"), quote.receiveAmount());
    }

    @Test
    void rejectsInvalidAmountsAndFeeConfiguration() {
        assertThrows(
                IllegalArgumentException.class,
                () -> CrossChainBridgeCalculator.quote(
                        new BigDecimal("1.0000001"),
                        new BigDecimal("0.1"),
                        new BigDecimal("0.001")
                )
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> CrossChainBridgeCalculator.quote(
                        new BigDecimal("0.1"),
                        new BigDecimal("0.1"),
                        BigDecimal.ZERO
                )
        );
    }
}
