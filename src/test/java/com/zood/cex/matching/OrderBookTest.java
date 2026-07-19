package com.zood.cex.matching;

import com.zood.cex.matching.domain.OrderBookIndexType;
import com.zood.cex.matching.domain.OrderEventType;
import com.zood.cex.matching.domain.OrderStatus;
import com.zood.cex.matching.domain.OrderTimeInForce;
import com.zood.cex.matching.command.PlaceOrderCommand;
import com.zood.cex.matching.engine.CommandResult;
import com.zood.cex.matching.engine.SymbolEngine;
import com.zood.cex.matching.infrastructure.messaging.OrderEventPublisher;
import com.zood.cex.matching.infrastructure.wal.FileMatchingWriteAheadLog;
import com.zood.cex.matching.marketmaker.BasicMarketMakerRiskManager;
import com.zood.cex.matching.marketmaker.MarketMakerGateway;
import com.zood.cex.matching.marketmaker.MarketMakerQuoteBook;
import com.zood.cex.matching.marketmaker.MarketMakerRegistry;
import com.zood.cex.matching.marketmaker.MarketMakerRouter;
import com.zood.cex.matching.marketmaker.adapter.MockMarketMakerAdapter;
import com.zood.cex.matching.service.TradingPairMatchingService;
import com.zood.cex.matching.vo.MatchResult;
import com.zood.cex.matching.vo.ModifyOrderRequest;
import com.zood.cex.matching.vo.OrderBookSnapshot;
import com.zood.cex.matching.vo.OrderEvent;
import com.zood.cex.matching.vo.OrderRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderBookTest {
    @TempDir
    Path tempDir;

    @Test
    void limitOrderRestsWhenItDoesNotCross() {
        TradingPairMatchingService service = new TradingPairMatchingService("ETH-USDT");

        MatchResult result = service.submit(OrderRequest.limitBuy(
                "bid-1",
                "alice",
                "ETH-USDT",
                bd("3000"),
                bd("2")
        ));

        assertEquals(OrderStatus.NEW, result.order().status());
        assertTrue(result.trades().isEmpty());

        OrderBookSnapshot snapshot = service.snapshot(10);
        assertEquals(1, snapshot.bids().size());
        assertEquals(bd("3000"), snapshot.bids().getFirst().price());
        assertEquals(bd("2"), snapshot.bids().getFirst().quantity());
    }

    @Test
    void duplicateClientOrderIdReturnsOriginalOrderWithoutRestingTwice() {
        TradingPairMatchingService service = new TradingPairMatchingService("ETH-USDT");
        OrderRequest request = OrderRequest.limitBuy("client-1", "alice", "ETH-USDT", bd("3000"), bd("2"));

        MatchResult first = service.submit(request);
        MatchResult duplicate = service.submit(request);

        assertEquals(first.order().orderId(), duplicate.order().orderId());
        assertTrue(duplicate.trades().isEmpty());
        OrderBookSnapshot snapshot = service.snapshot(10);
        assertEquals(1, snapshot.bids().size());
        assertEquals(bd("2"), snapshot.bids().getFirst().quantity());
    }

    @Test
    void duplicateClientOrderIdDoesNotPublishAcceptedEventTwice() {
        List<OrderEvent> events = new ArrayList<>();
        TradingPairMatchingService service = new TradingPairMatchingService("ETH-USDT", events::add);
        OrderRequest request = OrderRequest.limitBuy("client-1", "alice", "ETH-USDT", bd("3000"), bd("2"));

        service.submit(request);
        service.submit(request);

        assertEquals(1, events.size());
        assertEquals(OrderEventType.ORDER_ACCEPTED, events.getFirst().type());
    }

    @Test
    void ordersForUserIncludesOpenAndCompletedOrdersWithoutLeakingOtherUsers() {
        TradingPairMatchingService service = new TradingPairMatchingService("ETH-USDT");
        service.submit(OrderRequest.limitSell("alice-ask", "alice", "ETH-USDT", bd("3000"), bd("1")));
        service.submit(OrderRequest.limitBuy("bob-fill", "bob", "ETH-USDT", bd("3000"), bd("1")));
        service.submit(OrderRequest.limitBuy("alice-open", "alice", "ETH-USDT", bd("2900"), bd("2")));

        var orders = service.ordersForUser("alice");

        assertEquals(2, orders.size());
        assertEquals("alice-open", orders.getFirst().clientOrderId());
        assertEquals(OrderStatus.NEW, orders.getFirst().status());
        assertEquals(OrderStatus.FILLED, orders.getLast().status());
        assertTrue(orders.stream().allMatch(order -> order.userId().equals("alice")));
    }

    @Test
    void matchesByPriceThenTimePriority() {
        TradingPairMatchingService service = new TradingPairMatchingService("BTC-USDT");

        MatchResult firstAsk = service.submit(OrderRequest.limitSell("ask-1", "alice", "BTC-USDT", bd("100"), bd("1")));
        MatchResult secondAsk = service.submit(OrderRequest.limitSell("ask-2", "bob", "BTC-USDT", bd("99"), bd("1")));
        MatchResult thirdAsk = service.submit(OrderRequest.limitSell("ask-3", "carol", "BTC-USDT", bd("99"), bd("1")));

        MatchResult buy = service.submit(OrderRequest.limitBuy("bid-1", "dave", "BTC-USDT", bd("101"), bd("2.5")));

        assertEquals(OrderStatus.FILLED, buy.order().status());
        assertEquals(3, buy.trades().size());
        assertEquals(secondAsk.order().orderId(), buy.trades().get(0).makerOrderId());
        assertEquals(thirdAsk.order().orderId(), buy.trades().get(1).makerOrderId());
        assertEquals(firstAsk.order().orderId(), buy.trades().get(2).makerOrderId());
        assertEquals(bd("99"), buy.trades().get(0).price());
        assertEquals(bd("99"), buy.trades().get(1).price());
        assertEquals(bd("100"), buy.trades().get(2).price());
        assertEquals(bd("0.5"), firstAsk.order().remainingQuantity());
    }

    @Test
    void partialFillLeavesMakerRemainderOnBook() {
        TradingPairMatchingService service = new TradingPairMatchingService("SOL-USDT");

        MatchResult ask = service.submit(OrderRequest.limitSell("ask-1", "alice", "SOL-USDT", bd("150"), bd("10")));

        MatchResult buy = service.submit(OrderRequest.limitBuy("bid-1", "bob", "SOL-USDT", bd("150"), bd("4")));

        assertEquals(OrderStatus.FILLED, buy.order().status());
        assertEquals(OrderStatus.PARTIALLY_FILLED, ask.order().status());
        assertEquals(bd("6"), ask.order().remainingQuantity());

        OrderBookSnapshot snapshot = service.snapshot(10);
        assertEquals(bd("6"), snapshot.asks().getFirst().quantity());
    }

    @Test
    void marketOrderConsumesLiquidityAndCancelsUnfilledRemainder() {
        TradingPairMatchingService service = new TradingPairMatchingService("DOGE-USDT");

        service.submit(OrderRequest.limitSell("ask-1", "alice", "DOGE-USDT", bd("1.00"), bd("100")));

        MatchResult buy = service.submit(OrderRequest.marketBuy("market-1", "bob", "DOGE-USDT", bd("120")));

        assertEquals(OrderStatus.CANCELED, buy.order().status());
        assertEquals(bd("20"), buy.order().remainingQuantity());
        assertEquals(1, buy.trades().size());
        assertTrue(service.snapshot(10).asks().isEmpty());
    }

    @Test
    void iocLimitOrderDoesNotRestUnfilledRemainder() {
        TradingPairMatchingService service = new TradingPairMatchingService("ETH-USDT");

        MatchResult result = service.submit(OrderRequest.limitBuy(
                "ioc-bid-1",
                "alice",
                "ETH-USDT",
                bd("3000"),
                bd("2"),
                OrderTimeInForce.IOC
        ));

        assertEquals(OrderStatus.CANCELED, result.order().status());
        assertTrue(service.snapshot(10).bids().isEmpty());
    }

    @Test
    void fokLimitOrderRejectsWhenFullQuantityIsUnavailable() {
        TradingPairMatchingService service = new TradingPairMatchingService("BTC-USDT");

        service.submit(OrderRequest.limitSell("ask-1", "alice", "BTC-USDT", bd("100"), bd("1")));

        MatchResult result = service.submit(OrderRequest.limitBuy(
                "fok-bid-1",
                "bob",
                "BTC-USDT",
                bd("100"),
                bd("2"),
                OrderTimeInForce.FOK
        ));

        assertEquals(OrderStatus.REJECTED, result.order().status());
        assertTrue(result.trades().isEmpty());
        assertEquals(bd("1"), service.snapshot(10).asks().getFirst().quantity());
    }

    @Test
    void postOnlyLimitOrderRejectsWhenItWouldTakeLiquidity() {
        TradingPairMatchingService service = new TradingPairMatchingService("SOL-USDT");

        service.submit(OrderRequest.limitSell("ask-1", "alice", "SOL-USDT", bd("50"), bd("1")));

        MatchResult result = service.submit(OrderRequest.limitBuy(
                "post-only-bid-1",
                "bob",
                "SOL-USDT",
                bd("50"),
                bd("1"),
                OrderTimeInForce.POST_ONLY
        ));

        assertEquals(OrderStatus.REJECTED, result.order().status());
        assertTrue(result.trades().isEmpty());
        assertTrue(service.snapshot(10).bids().isEmpty());
    }

    @Test
    void canceledOrderIsNotMatched() {
        TradingPairMatchingService service = new TradingPairMatchingService("BNB-USDT");

        MatchResult ask = service.submit(OrderRequest.limitSell("ask-1", "alice", "BNB-USDT", bd("500"), bd("3")));

        assertTrue(service.cancel(ask.order().orderId()).isPresent());
        MatchResult buy = service.submit(OrderRequest.limitBuy("bid-1", "bob", "BNB-USDT", bd("600"), bd("3")));

        assertTrue(buy.trades().isEmpty());
        assertEquals(OrderStatus.NEW, buy.order().status());
        assertTrue(service.snapshot(10).asks().isEmpty());
    }

    @Test
    void pairServiceRejectsOrdersFromOtherSymbols() {
        TradingPairMatchingService service = new TradingPairMatchingService("BTC-USDT");

        IllegalArgumentException error = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> service.submit(OrderRequest.limitBuy("bid-1", "alice", "ETH-USDT", bd("3000"), bd("1")))
        );

        assertEquals("request symbol does not match this order book", error.getMessage());
    }

    @Test
    void publishesOrderAndTradeEventsAfterMatching() {
        List<OrderEvent> events = new ArrayList<>();
        TradingPairMatchingService service = new TradingPairMatchingService("BTC-USDT", events::add);

        service.submit(OrderRequest.limitSell("ask-1", "alice", "BTC-USDT", bd("100"), bd("1")));
        service.submit(OrderRequest.limitBuy("bid-1", "bob", "BTC-USDT", bd("100"), bd("1")));

        assertEquals(3, events.size());
        assertEquals(OrderEventType.ORDER_ACCEPTED, events.get(0).type());
        assertEquals(OrderEventType.ORDER_ACCEPTED, events.get(1).type());
        assertEquals(OrderEventType.TRADE_EXECUTED, events.get(2).type());
    }

    @Test
    void skipListAndRedBlackTreeProduceSameMatchingResult() {
        TradingPairMatchingService skipList = new TradingPairMatchingService("ETH-USDT", OrderBookIndexType.SKIP_LIST);
        TradingPairMatchingService redBlackTree = new TradingPairMatchingService("ETH-USDT", OrderBookIndexType.RED_BLACK_TREE);

        submitSameLiquidity(skipList);
        submitSameLiquidity(redBlackTree);

        MatchResult skipListResult = skipList.submit(OrderRequest.limitBuy("bid-1", "taker", "ETH-USDT", bd("101"), bd("2.5")));
        MatchResult redBlackTreeResult = redBlackTree.submit(OrderRequest.limitBuy("bid-1", "taker", "ETH-USDT", bd("101"), bd("2.5")));

        assertEquals(OrderBookIndexType.SKIP_LIST, skipList.indexType());
        assertEquals(OrderBookIndexType.RED_BLACK_TREE, redBlackTree.indexType());
        assertEquals(skipListResult.trades().size(), redBlackTreeResult.trades().size());
        assertEquals(skipListResult.order().remainingQuantity(), redBlackTreeResult.order().remainingQuantity());
        assertEquals(skipList.snapshot(10).asks(), redBlackTree.snapshot(10).asks());
    }

    @Test
    void writeAheadLogRestoresOpenBookAfterRestart() {
        Path walPath = tempDir.resolve("eth-usdt.wal");

        try (FileMatchingWriteAheadLog wal = new FileMatchingWriteAheadLog(walPath)) {
            TradingPairMatchingService service = new TradingPairMatchingService(
                    "ETH-USDT",
                    OrderBookIndexType.SKIP_LIST,
                    OrderEventPublisher.noop(),
                    wal
            );
            service.submit(OrderRequest.limitBuy("bid-1", "alice", "ETH-USDT", bd("3000"), bd("2")));
            service.submit(OrderRequest.limitSell("ask-1", "bob", "ETH-USDT", bd("3100"), bd("1.5")));
        }

        try (FileMatchingWriteAheadLog wal = new FileMatchingWriteAheadLog(walPath)) {
            TradingPairMatchingService recovered = new TradingPairMatchingService(
                    "ETH-USDT",
                    OrderBookIndexType.SKIP_LIST,
                    OrderEventPublisher.noop(),
                    wal
            );

            OrderBookSnapshot snapshot = recovered.snapshot(10);
            assertEquals(bd("2"), snapshot.bids().getFirst().quantity());
            assertEquals(bd("3000"), snapshot.bids().getFirst().price());
            assertEquals(bd("1.5"), snapshot.asks().getFirst().quantity());
            assertEquals(bd("3100"), snapshot.asks().getFirst().price());
        }
    }

    @Test
    void writeAheadLogRestoresCancelsAfterRestart() {
        Path walPath = tempDir.resolve("btc-usdt.wal");

        try (FileMatchingWriteAheadLog wal = new FileMatchingWriteAheadLog(walPath)) {
            TradingPairMatchingService service = new TradingPairMatchingService(
                    "BTC-USDT",
                    OrderBookIndexType.RED_BLACK_TREE,
                    OrderEventPublisher.noop(),
                    wal
            );
            MatchResult ask = service.submit(OrderRequest.limitSell("ask-1", "alice", "BTC-USDT", bd("100"), bd("1")));
            service.cancel(ask.order().orderId());
        }

        try (FileMatchingWriteAheadLog wal = new FileMatchingWriteAheadLog(walPath)) {
            TradingPairMatchingService recovered = new TradingPairMatchingService(
                    "BTC-USDT",
                    OrderBookIndexType.RED_BLACK_TREE,
                    OrderEventPublisher.noop(),
                    wal
            );

            assertTrue(recovered.snapshot(10).asks().isEmpty());
            assertTrue(recovered.findOpenOrder(1).isEmpty());
        }
    }

    @Test
    void writeAheadLogRestoresModifyCommandsAfterRestart() {
        Path walPath = tempDir.resolve("modify-btc-usdt.wal");

        try (FileMatchingWriteAheadLog wal = new FileMatchingWriteAheadLog(walPath)) {
            TradingPairMatchingService service = new TradingPairMatchingService(
                    "BTC-USDT",
                    OrderBookIndexType.SKIP_LIST,
                    OrderEventPublisher.noop(),
                    wal
            );
            MatchResult order = service.submit(OrderRequest.limitBuy("bid-1", "alice", "BTC-USDT", bd("100"), bd("1")));
            service.modify(new ModifyOrderRequest("alice", "BTC-USDT", order.order().orderId(), bd("101"), bd("2")));
        }

        try (FileMatchingWriteAheadLog wal = new FileMatchingWriteAheadLog(walPath)) {
            TradingPairMatchingService recovered = new TradingPairMatchingService(
                    "BTC-USDT",
                    OrderBookIndexType.SKIP_LIST,
                    OrderEventPublisher.noop(),
                    wal
            );

            OrderBookSnapshot snapshot = recovered.snapshot(10);
            assertEquals(bd("101"), snapshot.bids().getFirst().price());
            assertEquals(bd("2"), snapshot.bids().getFirst().quantity());
            assertTrue(recovered.findOpenOrder(1).isEmpty());
            assertTrue(recovered.findOpenOrder(2).isPresent());
        }
    }

    @Test
    void symbolEngineSerializesCommandsForOneTradingPair() throws Exception {
        TradingPairMatchingService service = new TradingPairMatchingService("ETH-USDT");

        try (SymbolEngine engine = new SymbolEngine("ETH-USDT", service, 16)) {
            CommandResult result = engine.submit(new PlaceOrderCommand(
                    "cmd-1",
                    OrderRequest.limitBuy("bid-1", "alice", "ETH-USDT", bd("3000"), bd("1"))
            )).get(1, TimeUnit.SECONDS);

            assertTrue(result.accepted());
            assertEquals(OrderStatus.NEW, result.matchResult().order().status());
            assertEquals(bd("1"), service.snapshot(10).bids().getFirst().quantity());
        }
    }

    @Test
    void marketOrderCanFillFromMockMarketMakerWhenInternalBookIsEmpty() {
        MarketMakerSetup marketMakerSetup = marketMakerSetup("BTC-USDT", bd("2"));
        TradingPairMatchingService service = new TradingPairMatchingService(
                "BTC-USDT",
                OrderBookIndexType.SKIP_LIST,
                OrderEventPublisher.noop(),
                com.zood.cex.matching.infrastructure.wal.MatchingWriteAheadLog.noop(),
                marketMakerSetup.gateway()
        );

        MatchResult result = service.submit(OrderRequest.marketBuy("market-1", "alice", "BTC-USDT", bd("2")));

        assertEquals(OrderStatus.FILLED, result.order().status());
        assertEquals(bd("0"), result.order().remainingQuantity());
        assertEquals(1, result.externalExecutions().size());
        assertEquals("mock-mm", result.externalExecutions().getFirst().route().marketMakerId());
    }

    @Test
    void limitOrderUsesInternalLiquidityBeforeMarketMakerRoute() {
        MarketMakerSetup marketMakerSetup = marketMakerSetup("BTC-USDT", bd("1"));
        TradingPairMatchingService service = new TradingPairMatchingService(
                "BTC-USDT",
                OrderBookIndexType.SKIP_LIST,
                OrderEventPublisher.noop(),
                com.zood.cex.matching.infrastructure.wal.MatchingWriteAheadLog.noop(),
                marketMakerSetup.gateway()
        );

        service.submit(OrderRequest.limitSell("ask-1", "maker", "BTC-USDT", bd("99"), bd("1")));
        MatchResult result = service.submit(
                OrderRequest.limitBuy("bid-1", "taker", "BTC-USDT", bd("100"), bd("2")).withExternalLiquidity()
        );

        assertEquals(1, result.trades().size());
        assertEquals(1, result.externalExecutions().size());
        assertEquals(OrderStatus.FILLED, result.order().status());
        assertTrue(service.snapshot(10).asks().isEmpty());
    }

    private static void submitSameLiquidity(TradingPairMatchingService service) {
        service.submit(OrderRequest.limitSell("ask-1", "alice", "ETH-USDT", bd("100"), bd("1")));
        service.submit(OrderRequest.limitSell("ask-2", "bob", "ETH-USDT", bd("99"), bd("1")));
        service.submit(OrderRequest.limitSell("ask-3", "carol", "ETH-USDT", bd("99"), bd("1")));
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static MarketMakerSetup marketMakerSetup(String symbol, BigDecimal quantity) {
        MockMarketMakerAdapter adapter = new MockMarketMakerAdapter("mock-mm");
        MarketMakerRegistry registry = new MarketMakerRegistry();
        registry.register(adapter);
        MarketMakerQuoteBook quoteBook = new MarketMakerQuoteBook();
        quoteBook.update(adapter.getQuote(symbol, com.zood.cex.matching.domain.Side.SELL, quantity));
        MarketMakerRouter router = new MarketMakerRouter(quoteBook, registry, new BasicMarketMakerRiskManager());
        return new MarketMakerSetup(new MarketMakerGateway(router, registry));
    }

    private record MarketMakerSetup(MarketMakerGateway gateway) {
    }
}
