package com.zood.cex.matching.service;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PublicMarketTickerServiceTest {
    @Test
    void normalizesAndDeduplicatesRequestedSymbols() {
        assertEquals(
                Set.of("BTC-USDT", "ETH-USDT"),
                PublicMarketTickerService.normalizeSymbols("btc-usdt, ETH-USDT,btc-usdt")
        );
    }

    @Test
    void rejectsNonUsdtOrMalformedSymbols() {
        assertThrows(
                IllegalArgumentException.class,
                () -> PublicMarketTickerService.normalizeSymbols("BTC-USDC")
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> PublicMarketTickerService.normalizeSymbols("../../etc/passwd")
        );
    }
}
