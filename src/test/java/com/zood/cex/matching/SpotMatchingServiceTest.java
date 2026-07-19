package com.zood.cex.matching;

import com.zood.cex.matching.domain.OrderStatus;
import com.zood.cex.matching.engine.SymbolEngineStats;
import com.zood.cex.matching.config.MatchingSpringConfig;
import com.zood.cex.matching.service.SpotMatchingService;
import com.zood.cex.matching.service.SpotSettlementGateway;
import com.zood.cex.matching.vo.MatchResult;
import com.zood.cex.matching.vo.OrderBookSnapshot;
import com.zood.cex.matching.vo.OrderRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpotMatchingServiceTest {
    @Test
    void serializesConcurrentOrdersThroughOneSymbolEngine() throws Exception {
        int orders = 200;
        try (SpotMatchingService service = new SpotMatchingService(1_024)) {
            ExecutorService executor = Executors.newFixedThreadPool(8);
            try {
                List<Future<MatchResult>> futures = new ArrayList<>();
                for (int i = 0; i < orders; i++) {
                    int index = i;
                    futures.add(executor.submit(() -> service.submit(OrderRequest.limitBuy(
                            "bid-" + index,
                            "user-" + index,
                            "ETH-USDT",
                            bd("3000"),
                            bd("1")
                    ))));
                }
                for (Future<MatchResult> future : futures) {
                    assertEquals(OrderStatus.NEW, future.get(2, TimeUnit.SECONDS).order().status());
                }
            } finally {
                executor.shutdownNow();
            }

            OrderBookSnapshot snapshot = service.snapshot("ETH-USDT", 10);
            assertEquals(1, snapshot.bids().size());
            assertEquals(bd("3000"), snapshot.bids().getFirst().price());
            assertEquals(bd("200"), snapshot.bids().getFirst().quantity());

            SymbolEngineStats stats = service.engineStats("ETH-USDT").orElseThrow();
            assertEquals("ETH-USDT", stats.symbol());
            assertEquals("OK", stats.healthStatus());
            assertEquals(0, stats.queueSize());
            assertEquals(1_024, stats.queueCapacity());
            assertEquals(0, stats.rejectedTasks());
            assertTrue(stats.processedTasks() >= orders);
            assertTrue(stats.p95TaskDurationMicros() >= 0);
            assertTrue(stats.lastProcessedAt() != null);
        }
    }

    @Test
    void springConfigPreStartsConfiguredSymbolEngines() {
        MatchingSpringConfig config = new MatchingSpringConfig();

        try (SpotMatchingService service = config.spotMatchingService(
                128,
                3_000,
                "BTC-USDT,ETH-USDT,SOL-USDT",
                SpotSettlementGateway.noop()
        )) {
            List<String> symbols = service.engineStats().stream()
                    .map(SymbolEngineStats::symbol)
                    .toList();

            assertEquals(List.of("BTC-USDT", "ETH-USDT", "SOL-USDT"), symbols);
        }
    }

    @Test
    void rejectsNonPositiveCommandTimeout() {
        assertThrows(IllegalArgumentException.class, () -> new SpotMatchingService(128, Duration.ZERO));
    }

    @Test
    void settlesEveryInternalTradeWithAccessToBothOrders() {
        List<String> settledClientOrders = new ArrayList<>();
        SpotSettlementGateway gateway = new SpotSettlementGateway() {
            @Override
            public void settle(MatchResult result, OrderLookup orderLookup) {
                result.trades().forEach(trade -> {
                    settledClientOrders.add(orderLookup.find(trade.symbol(), trade.takerOrderId())
                            .orElseThrow().clientOrderId());
                    settledClientOrders.add(orderLookup.find(trade.symbol(), trade.makerOrderId())
                            .orElseThrow().clientOrderId());
                });
            }

            @Override
            public void release(com.zood.cex.matching.domain.Order order) {
            }
        };

        try (SpotMatchingService service = new SpotMatchingService(128, Duration.ofSeconds(1), gateway)) {
            service.submit(OrderRequest.limitSell("maker", "market-maker", "ETH-USDT", bd("1800"), bd("0.02")));
            MatchResult result = service.submit(
                    OrderRequest.limitBuy("taker", "user", "ETH-USDT", bd("1800"), bd("0.02"))
            );

            assertEquals(1, result.trades().size());
            assertEquals(List.of("taker", "maker"), settledClientOrders);
        }
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
