package com.zood.cex.matching.engine;

import com.zood.cex.matching.command.CancelOrderCommand;
import com.zood.cex.matching.command.ExternalFillCommand;
import com.zood.cex.matching.command.ExternalRejectCommand;
import com.zood.cex.matching.command.ExternalRouteCommand;
import com.zood.cex.matching.command.ExternalTimeoutCommand;
import com.zood.cex.matching.command.MatchingCommand;
import com.zood.cex.matching.command.ModifyOrderCommand;
import com.zood.cex.matching.command.PlaceOrderCommand;
import com.zood.cex.matching.domain.Order;
import com.zood.cex.matching.domain.Trade;
import com.zood.cex.matching.service.TradingPairMatchingService;
import com.zood.cex.matching.vo.MatchResult;
import com.zood.cex.matching.vo.OrderBookSnapshot;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

public final class SymbolEngine implements AutoCloseable {
    private static final int HEALTH_BUSY_QUEUE_BPS = 7_000;
    private static final int HEALTH_DEGRADED_QUEUE_BPS = 9_000;
    private static final long HEALTH_BUSY_P95_MICROS = 100_000;
    private static final long HEALTH_DEGRADED_P95_MICROS = 500_000;
    private static final int LATENCY_WINDOW_SIZE = 512;

    private final String symbol;
    private final TradingPairMatchingService matchingService;
    private final BlockingQueue<QueuedTask<?>> commandQueue;
    private final int commandQueueCapacity;
    private final Thread worker;
    private final Instant startedAt = Instant.now();
    private final AtomicLong submittedTasks = new AtomicLong();
    private final AtomicLong processedTasks = new AtomicLong();
    private final AtomicLong rejectedTasks = new AtomicLong();
    private final AtomicLong failedTasks = new AtomicLong();
    private final AtomicLong lastTaskDurationNanos = new AtomicLong();
    private final AtomicLong totalTaskDurationNanos = new AtomicLong();
    private final AtomicLong maxTaskDurationNanos = new AtomicLong();
    private final AtomicInteger maxObservedQueueSize = new AtomicInteger();
    private final AtomicReference<Instant> lastProcessedAt = new AtomicReference<>();
    private final AtomicReference<String> lastFailureMessage = new AtomicReference<>();
    private final LatencyWindow latencyWindow = new LatencyWindow(LATENCY_WINDOW_SIZE);
    private volatile boolean running = true;

    public SymbolEngine(String symbol, TradingPairMatchingService matchingService, int commandQueueSize) {
        this.symbol = requireText(symbol, "symbol").toUpperCase();
        this.matchingService = Objects.requireNonNull(matchingService, "matchingService");
        this.commandQueueCapacity = commandQueueSize;
        this.commandQueue = new LinkedBlockingQueue<>(commandQueueSize);
        this.worker = new Thread(this::runLoop, "symbol-engine-" + this.symbol);
        this.worker.start();
    }

    public String symbol() {
        return symbol;
    }

    public CompletableFuture<CommandResult> submit(MatchingCommand command) {
        Objects.requireNonNull(command, "command");
        if (!running) {
            rejectedTasks.incrementAndGet();
            return CompletableFuture.completedFuture(CommandResult.rejected(command.commandId(), "symbol engine is stopped"));
        }
        if (!symbol.equals(command.symbol())) {
            rejectedTasks.incrementAndGet();
            return CompletableFuture.completedFuture(CommandResult.rejected(
                    command.commandId(),
                    "command symbol does not match this symbol engine"
            ));
        }

        return enqueueCommand(command);
    }

    public CompletableFuture<OrderBookSnapshot> snapshot(int depth) {
        return enqueue(() -> matchingService.snapshot(depth));
    }

    public CompletableFuture<List<Trade>> recentTrades(int limit) {
        return enqueue(() -> matchingService.recentTrades(limit));
    }

    public CompletableFuture<Optional<Order>> findOpenOrder(long orderId) {
        return enqueue(() -> matchingService.findOpenOrder(orderId));
    }

    public CompletableFuture<Optional<Order>> findOrder(long orderId) {
        return enqueue(() -> matchingService.findOrder(orderId));
    }

    public CompletableFuture<List<Long>> openOrderIdsForUser(String userId) {
        return enqueue(() -> matchingService.openOrderIdsForUser(userId));
    }

    public CompletableFuture<List<Order>> ordersForUser(String userId) {
        return enqueue(() -> matchingService.ordersForUser(userId));
    }

    public SymbolEngineStats stats() {
        int queueSize = commandQueue.size();
        int queueUtilizationBps = queueUtilizationBps(queueSize);
        LatencySnapshot latency = latencyWindow.snapshot();
        long processed = processedTasks.get();
        long averageMicros = processed == 0 ? 0 : TimeUnit.NANOSECONDS.toMicros(totalTaskDurationNanos.get() / processed);
        Health health = health(queueUtilizationBps, latency.p95Micros());
        return new SymbolEngineStats(
                symbol,
                running,
                health.status(),
                health.reasons(),
                worker.getName(),
                queueSize,
                commandQueueCapacity,
                commandQueue.remainingCapacity(),
                queueUtilizationBps,
                maxObservedQueueSize.get(),
                submittedTasks.get(),
                processed,
                rejectedTasks.get(),
                failedTasks.get(),
                TimeUnit.NANOSECONDS.toMicros(lastTaskDurationNanos.get()),
                averageMicros,
                TimeUnit.NANOSECONDS.toMicros(maxTaskDurationNanos.get()),
                latency.p50Micros(),
                latency.p95Micros(),
                latency.p99Micros(),
                startedAt,
                lastProcessedAt.get(),
                lastFailureMessage.get()
        );
    }

    private CompletableFuture<CommandResult> enqueueCommand(MatchingCommand command) {
        CompletableFuture<CommandResult> future = new CompletableFuture<>();
        if (!commandQueue.offer(new QueuedTask<>(() -> apply(command), future))) {
            rejectedTasks.incrementAndGet();
            future.complete(CommandResult.rejected(command.commandId(), "symbol engine command queue is full"));
        } else {
            submittedTasks.incrementAndGet();
            observeQueueSize();
        }
        return future;
    }

    private <T> CompletableFuture<T> enqueue(Supplier<T> task) {
        CompletableFuture<T> future = new CompletableFuture<>();
        if (!running) {
            rejectedTasks.incrementAndGet();
            future.completeExceptionally(new IllegalStateException("symbol engine is stopped"));
            return future;
        }
        if (!commandQueue.offer(new QueuedTask<>(task, future))) {
            rejectedTasks.incrementAndGet();
            future.completeExceptionally(new IllegalStateException("symbol engine command queue is full"));
        } else {
            submittedTasks.incrementAndGet();
            observeQueueSize();
        }
        return future;
    }

    private void runLoop() {
        while (running || !commandQueue.isEmpty()) {
            try {
                QueuedTask<?> queued = running ? commandQueue.take() : commandQueue.poll();
                if (queued != null) {
                    complete(queued);
                }
            } catch (InterruptedException exception) {
                running = false;
                if (commandQueue.isEmpty()) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    private void complete(QueuedTask<?> queued) {
        long started = System.nanoTime();
        RuntimeException failure = queued.complete();
        long duration = System.nanoTime() - started;
        recordDuration(duration);
        lastProcessedAt.set(Instant.now());
        processedTasks.incrementAndGet();
        if (failure != null) {
            failedTasks.incrementAndGet();
            lastFailureMessage.set(failure.getMessage());
        } else {
            lastFailureMessage.set(null);
        }
    }

    private void recordDuration(long durationNanos) {
        lastTaskDurationNanos.set(durationNanos);
        totalTaskDurationNanos.addAndGet(durationNanos);
        maxTaskDurationNanos.accumulateAndGet(durationNanos, Math::max);
        latencyWindow.record(durationNanos);
    }

    private void observeQueueSize() {
        int size = commandQueue.size();
        maxObservedQueueSize.accumulateAndGet(size, Math::max);
    }

    private int queueUtilizationBps(int queueSize) {
        if (commandQueueCapacity <= 0) {
            return 10_000;
        }
        return Math.min(10_000, (int) ((long) queueSize * 10_000 / commandQueueCapacity));
    }

    private Health health(int queueUtilizationBps, long p95Micros) {
        List<String> reasons = new ArrayList<>();
        if (!running) {
            reasons.add("engine is stopped");
            return new Health("STOPPED", List.copyOf(reasons));
        }
        if (queueUtilizationBps >= HEALTH_DEGRADED_QUEUE_BPS) {
            reasons.add("queue utilization is above 90%");
        }
        if (p95Micros >= HEALTH_DEGRADED_P95_MICROS) {
            reasons.add("p95 task duration is above 500ms");
        }
        if (lastFailureMessage.get() != null) {
            reasons.add("last task failed: " + lastFailureMessage.get());
        }
        if (!reasons.isEmpty()) {
            return new Health("DEGRADED", List.copyOf(reasons));
        }
        if (queueUtilizationBps >= HEALTH_BUSY_QUEUE_BPS) {
            reasons.add("queue utilization is above 70%");
        }
        if (p95Micros >= HEALTH_BUSY_P95_MICROS) {
            reasons.add("p95 task duration is above 100ms");
        }
        if (!reasons.isEmpty()) {
            return new Health("BUSY", List.copyOf(reasons));
        }
        return new Health("OK", List.of());
    }

    private CommandResult apply(MatchingCommand command) {
        return switch (command) {
            case PlaceOrderCommand place -> CommandResult.matched(command.commandId(), matchingService.submit(place.request()));
            case CancelOrderCommand cancel -> cancel(command);
            case ModifyOrderCommand modify -> modify(command);
            case ExternalRouteCommand ignored -> CommandResult.rejected(command.commandId(), "external route commands are WAL/audit commands");
            case ExternalFillCommand ignored -> CommandResult.rejected(command.commandId(), "external fill commands are WAL/audit commands");
            case ExternalRejectCommand ignored -> CommandResult.rejected(command.commandId(), "external reject commands are WAL/audit commands");
            case ExternalTimeoutCommand ignored -> CommandResult.rejected(command.commandId(), "external timeout commands are WAL/audit commands");
        };
    }

    private CommandResult cancel(MatchingCommand command) {
        CancelOrderCommand cancel = (CancelOrderCommand) command;
        Optional<Order> canceled = matchingService.cancel(cancel.orderId());
        return canceled
                .map(order -> CommandResult.canceled(command.commandId(), order))
                .orElseGet(() -> CommandResult.rejected(command.commandId(), "order is not open or does not exist"));
    }

    private CommandResult modify(MatchingCommand command) {
        ModifyOrderCommand modify = (ModifyOrderCommand) command;
        Optional<MatchResult> result = matchingService.modify(modify.request());
        return result
                .map(matchResult -> CommandResult.matched(command.commandId(), matchResult))
                .orElseGet(() -> CommandResult.rejected(command.commandId(), "order is not open or does not exist"));
    }

    @Override
    public void close() {
        running = false;
        worker.interrupt();
        try {
            worker.join(5_000);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private record QueuedTask<T>(Supplier<T> task, CompletableFuture<T> future) {
        private RuntimeException complete() {
            try {
                future.complete(task.get());
                return null;
            } catch (RuntimeException exception) {
                future.completeExceptionally(exception);
                return exception;
            }
        }
    }

    private record Health(String status, List<String> reasons) {
    }

    private record LatencySnapshot(long p50Micros, long p95Micros, long p99Micros) {
    }

    private static final class LatencyWindow {
        private final long[] durationsNanos;
        private int index;
        private int count;

        private LatencyWindow(int size) {
            this.durationsNanos = new long[size];
        }

        private synchronized void record(long durationNanos) {
            durationsNanos[index] = durationNanos;
            index = (index + 1) % durationsNanos.length;
            if (count < durationsNanos.length) {
                count++;
            }
        }

        private synchronized LatencySnapshot snapshot() {
            if (count == 0) {
                return new LatencySnapshot(0, 0, 0);
            }
            long[] values = Arrays.copyOf(durationsNanos, count);
            Arrays.sort(values);
            return new LatencySnapshot(
                    percentileMicros(values, 50),
                    percentileMicros(values, 95),
                    percentileMicros(values, 99)
            );
        }

        private static long percentileMicros(long[] sortedNanos, int percentile) {
            int index = (int) Math.ceil(sortedNanos.length * (percentile / 100.0)) - 1;
            int clamped = Math.max(0, Math.min(sortedNanos.length - 1, index));
            return TimeUnit.NANOSECONDS.toMicros(sortedNanos[clamped]);
        }
    }
}
