package com.zood.cex.matching.service;

import com.zood.cex.matching.command.CancelOrderCommand;
import com.zood.cex.matching.command.ModifyOrderCommand;
import com.zood.cex.matching.command.PlaceOrderCommand;
import com.zood.cex.matching.domain.Order;
import com.zood.cex.matching.domain.Trade;
import com.zood.cex.matching.engine.CommandResult;
import com.zood.cex.matching.engine.SymbolEngine;
import com.zood.cex.matching.engine.SymbolEngineStats;
import com.zood.cex.matching.vo.MatchResult;
import com.zood.cex.matching.vo.ModifyOrderRequest;
import com.zood.cex.matching.vo.OrderBookSnapshot;
import com.zood.cex.matching.vo.OrderRequest;

import java.time.Duration;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

public final class SpotMatchingService implements AutoCloseable {
    private static final int DEFAULT_COMMAND_QUEUE_SIZE = 100_000;
    private static final Duration DEFAULT_COMMAND_TIMEOUT = Duration.ofSeconds(3);

    private final Map<String, SymbolRuntime> runtimes = new ConcurrentHashMap<>();
    private final AtomicLong commandIds = new AtomicLong();
    private final int commandQueueSize;
    private final Duration commandTimeout;
    private final SpotSettlementGateway settlementGateway;

    public SpotMatchingService() {
        this(DEFAULT_COMMAND_QUEUE_SIZE);
    }

    public SpotMatchingService(int commandQueueSize) {
        this(commandQueueSize, DEFAULT_COMMAND_TIMEOUT);
    }

    public SpotMatchingService(int commandQueueSize, Duration commandTimeout) {
        this(commandQueueSize, commandTimeout, SpotSettlementGateway.noop());
    }

    public SpotMatchingService(
            int commandQueueSize,
            Duration commandTimeout,
            SpotSettlementGateway settlementGateway
    ) {
        if (commandQueueSize <= 0) {
            throw new IllegalArgumentException("commandQueueSize must be positive");
        }
        if (commandTimeout == null || commandTimeout.isZero() || commandTimeout.isNegative()) {
            throw new IllegalArgumentException("commandTimeout must be positive");
        }
        this.commandQueueSize = commandQueueSize;
        this.commandTimeout = commandTimeout;
        this.settlementGateway = java.util.Objects.requireNonNull(settlementGateway, "settlementGateway");
    }

    public MatchResult submit(OrderRequest request) {
        CommandResult result = await(runtime(request.symbol()).engine().submit(new PlaceOrderCommand(
                nextCommandId("place", request.symbol()),
                request
        )));
        if (!result.accepted()) {
            throw new IllegalStateException(result.rejectionReason());
        }
        MatchResult matchResult = result.matchResult();
        try {
            settlementGateway.settle(matchResult, this::findOrder);
        } catch (RuntimeException exception) {
            throw new SpotSettlementException(
                    "order matched but asset settlement failed; the reservation remains frozen for recovery",
                    exception
            );
        }
        return matchResult;
    }

    public Optional<Order> cancel(String symbol, long orderId) {
        SymbolRuntime runtime = runtimes.get(normalize(symbol));
        if (runtime == null) {
            return Optional.empty();
        }
        CommandResult result = await(runtime.engine().submit(new CancelOrderCommand(
                nextCommandId("cancel", symbol),
                symbol,
                orderId
        )));
        Optional<Order> canceled = result.optionalCanceledOrder();
        canceled.ifPresent(settlementGateway::release);
        return canceled;
    }

    public Optional<MatchResult> modify(ModifyOrderRequest request) {
        SymbolRuntime runtime = runtimes.get(normalize(request.symbol()));
        if (runtime == null) {
            return Optional.empty();
        }
        CommandResult result = await(runtime.engine().submit(new ModifyOrderCommand(
                nextCommandId("modify", request.symbol()),
                request
        )));
        return result.optionalMatchResult();
    }

    public OrderBookSnapshot snapshot(String symbol, int depth) {
        return await(runtime(symbol).engine().snapshot(depth));
    }

    public List<Trade> recentTrades(String symbol, int limit) {
        return await(runtime(symbol).engine().recentTrades(limit));
    }

    public List<Long> openOrderIdsForUser(String symbol, String userId) {
        return await(runtime(symbol).engine().openOrderIdsForUser(userId));
    }

    public List<Order> ordersForUser(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        return runtimes.values().stream()
                .flatMap(runtime -> await(runtime.engine().ordersForUser(userId)).stream())
                .sorted(Comparator.comparing(Order::createdAt).reversed()
                        .thenComparing(Comparator.comparingLong(Order::orderId).reversed()))
                .toList();
    }

    public Optional<Order> findOpenOrder(String symbol, long orderId) {
        SymbolRuntime runtime = runtimes.get(normalize(symbol));
        return runtime == null ? Optional.empty() : await(runtime.engine().findOpenOrder(orderId));
    }

    public Optional<Order> findOrder(String symbol, long orderId) {
        SymbolRuntime runtime = runtimes.get(normalize(symbol));
        return runtime == null ? Optional.empty() : await(runtime.engine().findOrder(orderId));
    }

    public void startSymbol(String symbol) {
        runtime(symbol);
    }

    public void startSymbols(Collection<String> symbols) {
        symbols.forEach(this::startSymbol);
    }

    public List<SymbolEngineStats> engineStats() {
        return runtimes.values().stream()
                .map(runtime -> runtime.engine().stats())
                .sorted(Comparator.comparing(SymbolEngineStats::symbol))
                .toList();
    }

    public Optional<SymbolEngineStats> engineStats(String symbol) {
        SymbolRuntime runtime = runtimes.get(normalize(symbol));
        return runtime == null ? Optional.empty() : Optional.of(runtime.engine().stats());
    }

    @Override
    public void close() {
        runtimes.values().forEach(runtime -> runtime.engine().close());
        runtimes.clear();
    }

    private SymbolRuntime runtime(String symbol) {
        return runtimes.computeIfAbsent(normalize(symbol), this::createRuntime);
    }

    private SymbolRuntime createRuntime(String symbol) {
        TradingPairMatchingService matchingService = new TradingPairMatchingService(symbol);
        SymbolEngine engine = new SymbolEngine(symbol, matchingService, commandQueueSize);
        return new SymbolRuntime(matchingService, engine);
    }

    private String nextCommandId(String prefix, String symbol) {
        return prefix + "-" + normalize(symbol) + "-" + commandIds.incrementAndGet();
    }

    private static String normalize(String symbol) {
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("symbol must not be blank");
        }
        return symbol.toUpperCase();
    }

    private <T> T await(java.util.concurrent.CompletableFuture<T> future) {
        try {
            return future.get(commandTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException exception) {
            future.cancel(false);
            throw new MatchingCommandTimeoutException(
                    "matching command timed out after " + commandTimeout.toMillis()
                            + "ms; retry with the same clientOrderId to avoid duplicate orders"
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new MatchingCommandTimeoutException("matching command interrupted while waiting for result");
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new CompletionException(exception.getCause());
        } catch (CompletionException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw exception;
        }
    }

    private record SymbolRuntime(TradingPairMatchingService matchingService, SymbolEngine engine) {
    }
}
