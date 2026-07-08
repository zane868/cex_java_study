package com.zood.cex.matching.command;

public record ExternalRejectCommand(
        String commandId,
        long orderId,
        String symbol,
        String marketMakerId,
        String clientRequestId,
        String rejectCode,
        String rejectReason
) implements MatchingCommand {
}
