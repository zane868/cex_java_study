package com.zood.cex.matching.service;

import com.zood.cex.matching.domain.Order;
import com.zood.cex.matching.domain.OrderBook;
import com.zood.cex.matching.domain.OrderBookIndexType;
import com.zood.cex.matching.domain.Trade;
import com.zood.cex.matching.infrastructure.messaging.OrderEventPublisher;
import com.zood.cex.matching.infrastructure.wal.MatchingWalRecord;
import com.zood.cex.matching.infrastructure.wal.MatchingWriteAheadLog;
import com.zood.cex.matching.marketmaker.MarketMakerExecution;
import com.zood.cex.matching.marketmaker.MarketMakerGateway;
import com.zood.cex.matching.marketmaker.RouteRequest;
import com.zood.cex.matching.marketmaker.dto.ExternalOrderStatus;
import com.zood.cex.matching.vo.MatchResult;
import com.zood.cex.matching.vo.ModifyOrderRequest;
import com.zood.cex.matching.vo.OrderBookSnapshot;
import com.zood.cex.matching.vo.OrderEvent;
import com.zood.cex.matching.vo.OrderRequest;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

public final class TradingPairMatchingService {
    private static final int MAX_RECENT_TRADES = 50;

    private final OrderBook orderBook;
    private final Deque<Trade> recentTrades = new ArrayDeque<>();
    private final OrderEventPublisher eventPublisher;
    private final MatchingWriteAheadLog writeAheadLog;
    private final MarketMakerGateway marketMakerGateway;

    public TradingPairMatchingService(String symbol) {
        this(symbol, OrderEventPublisher.noop());
    }

    public TradingPairMatchingService(String symbol, OrderEventPublisher eventPublisher) {
        this(symbol, OrderBookIndexType.SKIP_LIST, eventPublisher);
    }

    public TradingPairMatchingService(String symbol, OrderBookIndexType indexType) {
        this(symbol, indexType, OrderEventPublisher.noop());
    }

    public TradingPairMatchingService(String symbol, OrderBookIndexType indexType, OrderEventPublisher eventPublisher) {
        this(symbol, indexType, eventPublisher, MatchingWriteAheadLog.noop());
    }

    public TradingPairMatchingService(
            String symbol,
            OrderBookIndexType indexType,
            OrderEventPublisher eventPublisher,
            MatchingWriteAheadLog writeAheadLog
    ) {
        this(symbol, indexType, eventPublisher, writeAheadLog, null);
    }

    public TradingPairMatchingService(
            String symbol,
            OrderBookIndexType indexType,
            OrderEventPublisher eventPublisher,
            MatchingWriteAheadLog writeAheadLog,
            MarketMakerGateway marketMakerGateway
    ) {
        this.orderBook = new OrderBook(symbol, indexType);
        this.eventPublisher = eventPublisher;
        this.writeAheadLog = writeAheadLog;
        this.marketMakerGateway = marketMakerGateway;
        recoverFromWriteAheadLog();
    }

    public String symbol() {
        return orderBook.symbol();
    }

    public OrderBookIndexType indexType() {
        return orderBook.indexType();
    }

    public MatchResult submit(OrderRequest request) {
        OrderRequest effectiveRequest = marketMakerGateway == null ? request.withoutExternalLiquidity() : request;
        Optional<Order> existingOrder = orderBook.findByClientOrder(effectiveRequest);
        if (existingOrder.isPresent()) {
            return new MatchResult(existingOrder.get(), List.of());
        }
        writeAheadLog.appendSubmit(effectiveRequest);
        MatchResult result = orderBook.submit(effectiveRequest);
        eventPublisher.publish(OrderEvent.orderAccepted(result.order()));
        for (Trade trade : result.trades()) {
            rememberTrade(trade);
            eventPublisher.publish(OrderEvent.tradeExecuted(trade));
        }
        return routeRemainingToMarketMaker(result);
    }

    public Optional<Order> cancel(long orderId) {
        writeAheadLog.appendCancel(orderId);
        Optional<Order> canceled = orderBook.cancel(orderId);
        canceled.ifPresent(order -> eventPublisher.publish(OrderEvent.orderCanceled(order)));
        return canceled;
    }

    public Optional<MatchResult> modify(ModifyOrderRequest request) {
        writeAheadLog.appendModify(request);
        Optional<MatchResult> modified = orderBook.modify(request);
        modified.ifPresent(result -> {
            eventPublisher.publish(OrderEvent.orderAccepted(result.order()));
            for (Trade trade : result.trades()) {
                rememberTrade(trade);
                eventPublisher.publish(OrderEvent.tradeExecuted(trade));
            }
        });
        return modified;
    }

    public List<Trade> recentTrades(int limit) {
        synchronized (recentTrades) {
            return recentTrades.stream().limit(Math.max(limit, 0)).toList();
        }
    }

    public OrderBookSnapshot snapshot(int depth) {
        return orderBook.snapshot(depth);
    }

    public Optional<Order> findOpenOrder(long orderId) {
        return orderBook.findOpenOrder(orderId);
    }

    public Optional<Order> findOrder(long orderId) {
        return orderBook.findOrder(orderId);
    }

    public List<Long> openOrderIdsForUser(String userId) {
        return orderBook.openOrderIdsForUser(userId);
    }

    public List<Order> ordersForUser(String userId) {
        return orderBook.ordersForUser(userId);
    }

    private void rememberTrade(Trade trade) {
        synchronized (recentTrades) {
            recentTrades.addFirst(trade);
            while (recentTrades.size() > MAX_RECENT_TRADES) {
                recentTrades.removeLast();
            }
        }
    }

    private void recoverFromWriteAheadLog() {
        for (MatchingWalRecord record : writeAheadLog.readAll()) {
            switch (record.operation()) {
                case SUBMIT -> orderBook.submit(record.orderRequest());
                case CANCEL -> orderBook.cancel(record.orderId());
                case MODIFY -> orderBook.modify(record.modifyOrderRequest());
                case EXTERNAL_ROUTE, EXTERNAL_FILL, EXTERNAL_REJECT, EXTERNAL_TIMEOUT -> {
                }
            }
        }
    }

    private MatchResult routeRemainingToMarketMaker(MatchResult internalResult) {
        Order order = internalResult.order();
        if (marketMakerGateway == null
                || !order.allowExternalLiquidity()
                || order.remainingQuantity().signum() <= 0
                || order.timeInForce() == com.zood.cex.matching.domain.OrderTimeInForce.POST_ONLY) {
            return internalResult;
        }

        Optional<MarketMakerExecution> execution = marketMakerGateway.execute(RouteRequest.from(order));
        if (execution.isEmpty()) {
            orderBook.restRemaining(order);
            return internalResult;
        }

        MarketMakerExecution marketMakerExecution = execution.get();
        writeAheadLog.appendExternalRoute(marketMakerExecution);
        ExternalOrderStatus status = marketMakerExecution.response().status();
        if (status == ExternalOrderStatus.FILLED || status == ExternalOrderStatus.PARTIALLY_FILLED) {
            writeAheadLog.appendExternalFill(marketMakerExecution);
            order.applyExternalFill(marketMakerExecution.response().fillQuantity());
        } else if (status == ExternalOrderStatus.REJECTED) {
            writeAheadLog.appendExternalReject(marketMakerExecution);
            order.externalRejected();
            orderBook.restRemaining(order);
        } else if (status == ExternalOrderStatus.TIMEOUT) {
            writeAheadLog.appendExternalTimeout(marketMakerExecution);
            order.externalTimedOut();
        }
        return internalResult.withExternalExecution(marketMakerExecution);
    }
}
