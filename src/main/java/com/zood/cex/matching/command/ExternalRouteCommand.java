package com.zood.cex.matching.command;

import java.math.BigDecimal;

public record ExternalRouteCommand(
        String commandId,
        long orderId,
        String userId,
        String symbol,
        String marketMakerId,
        BigDecimal routePrice,
        BigDecimal routeQuantity,
        long quoteSeq,
        String clientRequestId
) implements MatchingCommand {
}
