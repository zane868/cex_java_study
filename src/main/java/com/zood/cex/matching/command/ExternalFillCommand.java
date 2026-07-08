package com.zood.cex.matching.command;

import java.math.BigDecimal;

public record ExternalFillCommand(
        String commandId,
        long orderId,
        String symbol,
        String externalOrderId,
        String marketMakerId,
        BigDecimal fillPrice,
        BigDecimal fillQuantity,
        BigDecimal fee
) implements MatchingCommand {
}
