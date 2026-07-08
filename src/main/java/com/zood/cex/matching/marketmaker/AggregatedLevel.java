package com.zood.cex.matching.marketmaker;

import java.math.BigDecimal;

public record AggregatedLevel(
        BigDecimal price,
        BigDecimal quantity,
        LiquiditySource source,
        String marketMakerId
) {
}
