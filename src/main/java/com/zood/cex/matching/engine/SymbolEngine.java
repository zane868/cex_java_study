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
import com.zood.cex.matching.service.TradingPairMatchingService;
import com.zood.cex.matching.vo.MatchResult;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;

public final class SymbolEngine implements AutoCloseable {
    private final String symbol;
    private final TradingPairMatchingService matchingService;
    private final BlockingQueue<QueuedCommand> commandQueue;
    private final Thread worker;
    private volatile boolean running = true;

    public SymbolEngine(String symbol, TradingPairMatchingService matchingService, int commandQueueSize) {
        this.symbol = requireText(symbol, "symbol").toUpperCase();
        this.matchingService = Objects.requireNonNull(matchingService, "matchingService");
        this.commandQueue = new LinkedBlockingQueue<>(commandQueueSize);
        this.worker = new Thread(this::runLoop, "symbol-engine-" + this.symbol);
        this.worker.start();
    }

    public String symbol() {
        return symbol;
    }

    public CompletableFuture<CommandResult> submit(MatchingCommand command) {
        Objects.requireNonNull(command, "command");
        if (!symbol.equals(command.symbol())) {
            return CompletableFuture.completedFuture(CommandResult.rejected(
                    command.commandId(),
                    "command symbol does not match this symbol engine"
            ));
        }

        CompletableFuture<CommandResult> future = new CompletableFuture<>();
        if (!commandQueue.offer(new QueuedCommand(command, future))) {
            future.complete(CommandResult.rejected(command.commandId(), "symbol engine command queue is full"));
        }
        return future;
    }

    private void runLoop() {
        while (running || !commandQueue.isEmpty()) {
            try {
                QueuedCommand queued = commandQueue.take();
                try {
                    queued.future().complete(apply(queued.command()));
                } catch (RuntimeException exception) {
                    queued.future().completeExceptionally(exception);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                running = false;
            }
        }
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
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private record QueuedCommand(MatchingCommand command, CompletableFuture<CommandResult> future) {
    }
}
