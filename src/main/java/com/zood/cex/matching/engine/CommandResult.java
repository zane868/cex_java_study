package com.zood.cex.matching.engine;

import com.zood.cex.matching.domain.Order;
import com.zood.cex.matching.vo.MatchResult;

import java.util.Optional;

public record CommandResult(
        String commandId,
        boolean accepted,
        MatchResult matchResult,
        Order canceledOrder,
        String rejectionReason
) {
    public static CommandResult matched(String commandId, MatchResult result) {
        return new CommandResult(commandId, true, result, null, null);
    }

    public static CommandResult canceled(String commandId, Order order) {
        return new CommandResult(commandId, true, null, order, null);
    }

    public static CommandResult rejected(String commandId, String reason) {
        return new CommandResult(commandId, false, null, null, reason);
    }

    public Optional<MatchResult> optionalMatchResult() {
        return Optional.ofNullable(matchResult);
    }

    public Optional<Order> optionalCanceledOrder() {
        return Optional.ofNullable(canceledOrder);
    }
}
