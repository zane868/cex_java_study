package com.zood.cex.perpetual.service;

import com.zood.cex.matching.domain.Side;
import com.zood.cex.perpetual.domain.PositionAction;
import com.zood.cex.perpetual.domain.PositionSide;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerpetualCalculatorTest {
    @Test
    void calculatesUsdtMarginedInitialMarginAndFee() {
        assertEquals(
                bd("100.000000000000000000"),
                PerpetualCalculator.initialMargin(bd("2000"), bd("0.5"), 10)
        );
        assertEquals(
                bd("0.500000000000000000"),
                PerpetualCalculator.fee(bd("2000"), bd("0.5"), bd("0.0005"))
        );
    }

    @Test
    void calculatesLongAndShortPnlWithOppositeSigns() {
        assertEquals(
                bd("50.0"),
                PerpetualCalculator.unrealizedPnl(
                        PositionSide.LONG,
                        bd("2000"),
                        bd("2100"),
                        bd("0.5")
                )
        );
        assertEquals(
                bd("-50.0"),
                PerpetualCalculator.unrealizedPnl(
                        PositionSide.SHORT,
                        bd("2000"),
                        bd("2100"),
                        bd("0.5")
                )
        );
    }

    @Test
    void calculatesIsolatedLiquidationThresholds() {
        BigDecimal longLiquidation = PerpetualCalculator.liquidationPrice(
                PositionSide.LONG,
                bd("2000"),
                bd("10"),
                bd("0.005")
        );
        BigDecimal shortLiquidation = PerpetualCalculator.liquidationPrice(
                PositionSide.SHORT,
                bd("2000"),
                bd("10"),
                bd("0.005")
        );

        assertEquals(bd("1809.045226130653266332"), longLiquidation);
        assertEquals(bd("2189.054726368159203980"), shortLiquidation);
        assertTrue(PerpetualCalculator.shouldLiquidate(
                PositionSide.LONG,
                bd("2000"),
                bd("1800"),
                bd("0.5"),
                bd("100"),
                bd("0.005")
        ));
        assertFalse(PerpetualCalculator.shouldLiquidate(
                PositionSide.LONG,
                bd("2000"),
                bd("1900"),
                bd("0.5"),
                bd("100"),
                bd("0.005")
        ));
    }

    @Test
    void derivesPositionSideFromOrderIntent() {
        assertEquals(PositionSide.LONG, PositionSide.from(Side.BUY, PositionAction.OPEN));
        assertEquals(PositionSide.SHORT, PositionSide.from(Side.SELL, PositionAction.OPEN));
        assertEquals(PositionSide.LONG, PositionSide.from(Side.SELL, PositionAction.CLOSE));
        assertEquals(PositionSide.SHORT, PositionSide.from(Side.BUY, PositionAction.CLOSE));
        assertThrows(IllegalArgumentException.class, () -> PositionSide.from(null, PositionAction.OPEN));
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
