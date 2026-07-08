package com.zood.cex.matching.marketmaker;

import java.math.BigDecimal;

public record MarketMakerRoute(
        String marketMakerId,
        BigDecimal price,
        BigDecimal quantity,
        long quoteSeq,
        RoutingStrategy strategy
) {
}
