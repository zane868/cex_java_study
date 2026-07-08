package com.zood.cex.matching.domain;

import java.math.BigDecimal;
import java.time.Instant;

public record Trade(
        long tradeId,
        String symbol,
        long takerOrderId,
        long makerOrderId,
        Side takerSide,
        BigDecimal price,
        BigDecimal quantity,
        Instant tradedAt
) {
}
