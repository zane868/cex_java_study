package com.zood.cex.matching.marketmaker;

import com.zood.cex.matching.domain.Side;
import com.zood.cex.matching.service.SpotMatchingService;
import com.zood.cex.matching.vo.OrderBookSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OkxDemoMarketMakerTest {
    @Test
    void maintainsIndependentBooksAndPrecisionForMultipleOkxMarkets() {
        Map<String, ReferenceMarketDataClient.MarketReferenceQuote> quotes = Map.of(
                "ETH-USDT", new ReferenceMarketDataClient.MarketReferenceQuote(
                        "ETH-USDT",
                        new BigDecimal("1842.37"),
                        new BigDecimal("1842.36"),
                        new BigDecimal("1842.38"),
                        Instant.parse("2026-07-18T06:00:00Z")
                ),
                "TRX-USDT", new ReferenceMarketDataClient.MarketReferenceQuote(
                        "TRX-USDT",
                        new BigDecimal("0.32315"),
                        new BigDecimal("0.32315"),
                        new BigDecimal("0.32316"),
                        Instant.parse("2026-07-18T06:00:00Z")
                )
        );
        ReferenceMarketDataClient marketData = quotes::get;

        try (SpotMatchingService matchingService = new SpotMatchingService(1_024)) {
            OkxDemoMarketMaker marketMaker = new OkxDemoMarketMaker(
                    matchingService,
                    marketData,
                    "ETH-USDT,TRX-USDT",
                    "ETH-USDT,TRX-USDT",
                    4,
                    ""
            );

            marketMaker.refresh();

            assertEquals(4, matchingService.snapshot("ETH-USDT", 20).bids().size());
            assertEquals(4, matchingService.snapshot("TRX-USDT", 20).bids().size());
            assertEquals(new BigDecimal("0.32315"), matchingService.snapshot("TRX-USDT", 20).bids().getFirst().price());
            assertEquals(new BigDecimal("0.32316"), matchingService.snapshot("TRX-USDT", 20).asks().getFirst().price());
            assertEquals(2, marketMaker.statuses().size());
            assertTrue(marketMaker.status("TRX-USDT").running());
            assertEquals("0.32315", marketMaker.status("TRX-USDT").referencePrice());
        }
    }

    @Test
    void rebuildsDepthAroundOkxQuoteAndCreatesInternalTrades() {
        ReferenceMarketDataClient marketData = instrument -> new ReferenceMarketDataClient.MarketReferenceQuote(
                instrument,
                new BigDecimal("1842.37"),
                new BigDecimal("1842.53"),
                new BigDecimal("1842.54"),
                Instant.parse("2026-07-18T06:00:00Z")
        );

        try (SpotMatchingService matchingService = new SpotMatchingService(1_024)) {
            matchingService.startSymbol("ETH-USDT");
            matchingService.submit(com.zood.cex.matching.vo.OrderRequest.limitBuy(
                    "recovered-bid", "demo-okx-market-maker", "ETH-USDT",
                    new BigDecimal("1700.00"), new BigDecimal("1.0000")
            ));
            matchingService.submit(com.zood.cex.matching.vo.OrderRequest.limitSell(
                    "recovered-ask", "demo-okx-market-maker", "ETH-USDT",
                    new BigDecimal("2000.00"), new BigDecimal("1.0000")
            ));
            OkxDemoMarketMaker marketMaker = new OkxDemoMarketMaker(
                    matchingService,
                    marketData,
                    "ETH-USDT",
                    "ETH-USDT",
                    6,
                    ""
            );

            marketMaker.refresh();

            OrderBookSnapshot snapshot = matchingService.snapshot("ETH-USDT", 20);
            assertEquals(6, snapshot.bids().size());
            assertEquals(6, snapshot.asks().size());
            assertEquals(new BigDecimal("1842.53"), snapshot.bids().getFirst().price());
            assertEquals(new BigDecimal("1842.54"), snapshot.asks().getFirst().price());
            assertEquals(1, matchingService.recentTrades("ETH-USDT", 10).size());
            assertEquals(Side.BUY, matchingService.recentTrades("ETH-USDT", 10).getFirst().takerSide());

            OkxDemoMarketMaker.Status status = marketMaker.status();
            assertTrue(status.running());
            assertEquals("OKX_PUBLIC_TICKER", status.source());
            assertEquals("1842.37", status.referencePrice());
            assertEquals(12, status.restingOrders());
            assertNull(status.lastError());

            marketMaker.refresh();
            assertEquals(6, matchingService.snapshot("ETH-USDT", 20).bids().size());
            assertEquals(2, matchingService.recentTrades("ETH-USDT", 10).size());
        }
    }

    @Test
    void keepsLastBookWhenOkxTemporarilyFails() {
        AtomicInteger requests = new AtomicInteger();
        ReferenceMarketDataClient marketData = instrument -> {
            if (requests.incrementAndGet() > 1) {
                throw new IllegalStateException("temporary OKX failure");
            }
            return new ReferenceMarketDataClient.MarketReferenceQuote(
                    instrument,
                    new BigDecimal("1842.37"),
                    new BigDecimal("1842.53"),
                    new BigDecimal("1842.54"),
                    Instant.parse("2026-07-18T06:00:00Z")
            );
        };

        try (SpotMatchingService matchingService = new SpotMatchingService(1_024)) {
            matchingService.startSymbol("ETH-USDT");
            OkxDemoMarketMaker marketMaker = new OkxDemoMarketMaker(
                    matchingService,
                    marketData,
                    "ETH-USDT",
                    "ETH-USDT",
                    4,
                    ""
            );
            marketMaker.refresh();
            OrderBookSnapshot beforeFailure = matchingService.snapshot("ETH-USDT", 20);

            marketMaker.refresh();

            OrderBookSnapshot afterFailure = matchingService.snapshot("ETH-USDT", 20);
            assertEquals(beforeFailure.bids().getFirst().price(), afterFailure.bids().getFirst().price());
            assertEquals(beforeFailure.asks().getFirst().price(), afterFailure.asks().getFirst().price());
            assertTrue(marketMaker.status().running());
            assertEquals("temporary OKX failure", marketMaker.status().lastError());
        }
    }

    @Test
    void usesConfiguredFallbackWhenOkxIsUnavailableAtStartup() {
        ReferenceMarketDataClient marketData = instrument -> {
            throw new IllegalStateException("OKX blocked by test environment");
        };

        try (SpotMatchingService matchingService = new SpotMatchingService(1_024)) {
            matchingService.startSymbol("ETH-USDT");
            OkxDemoMarketMaker marketMaker = new OkxDemoMarketMaker(
                    matchingService,
                    marketData,
                    "ETH-USDT",
                    "ETH-USDT",
                    4,
                    "1845.06"
            );

            marketMaker.refresh();

            assertTrue(marketMaker.status().running());
            assertEquals("CONFIGURED_FALLBACK", marketMaker.status().source());
            assertEquals("1845.06", marketMaker.status().referencePrice());
            assertEquals(4, matchingService.snapshot("ETH-USDT", 20).bids().size());
            assertEquals(1, matchingService.recentTrades("ETH-USDT", 10).size());
        }
    }

    @Test
    void buildsSimulatedBooksForEveryConfiguredTokenWhenOkxIsBlocked() {
        ReferenceMarketDataClient marketData = instrument -> {
            throw new IllegalStateException("OKX blocked by test environment");
        };
        List<String> symbols = List.of(
                "ETH-USDT",
                "BTC-USDT",
                "SOL-USDT",
                "TRX-USDT",
                "LINK-USDT",
                "USDC-USDT"
        );

        try (SpotMatchingService matchingService = new SpotMatchingService(1_024)) {
            OkxDemoMarketMaker marketMaker = new OkxDemoMarketMaker(
                    matchingService,
                    marketData,
                    String.join(",", symbols),
                    String.join(",", symbols),
                    4,
                    "1840.96,64072,74.98,0.32365,8.264,1.0007"
            );

            marketMaker.refresh();

            assertEquals(symbols.size(), marketMaker.statuses().size());
            for (String symbol : symbols) {
                assertTrue(marketMaker.status(symbol).running(), symbol);
                assertEquals("CONFIGURED_FALLBACK", marketMaker.status(symbol).source(), symbol);
                assertEquals(4, matchingService.snapshot(symbol, 20).bids().size(), symbol);
                assertEquals(4, matchingService.snapshot(symbol, 20).asks().size(), symbol);
                assertEquals(1, matchingService.recentTrades(symbol, 10).size(), symbol);
            }
        }
    }
}
