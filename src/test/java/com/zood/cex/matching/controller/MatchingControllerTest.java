package com.zood.cex.matching.controller;

import com.zood.cex.matching.vo.BookLevel;
import com.zood.cex.matching.vo.OrderBookSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MatchingControllerTest {
    @Test
    void quotesMarketBuyAcrossMultipleAskLevels() {
        OrderBookSnapshot snapshot = new OrderBookSnapshot(
                "ETH-USDT",
                List.of(),
                List.of(
                        new BookLevel(bd("1800"), bd("0.01")),
                        new BookLevel(bd("1810"), bd("0.02"))
                )
        );

        assertEquals(bd("36.10"), MatchingController.quoteForMarketBuy(snapshot, bd("0.02")));
    }

    @Test
    void rejectsMarketBuyWhenAskDepthIsInsufficient() {
        OrderBookSnapshot snapshot = new OrderBookSnapshot(
                "ETH-USDT",
                List.of(),
                List.of(new BookLevel(bd("1800"), bd("0.01")))
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> MatchingController.quoteForMarketBuy(snapshot, bd("0.02"))
        );
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
