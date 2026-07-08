package com.zood.cex.matching.command;

public record ExternalTimeoutCommand(
        String commandId,
        long orderId,
        String symbol,
        String marketMakerId,
        String clientRequestId,
        long timeoutMs
) implements MatchingCommand {
}
