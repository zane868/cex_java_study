package com.zood.cex.matching.marketmaker;

public enum RoutingStrategy {
    BEST_PRICE,
    LOWEST_LATENCY,
    WEIGHTED_ROUND_ROBIN,
    LIQUIDITY_FIRST,
    RISK_SCORE_FIRST
}
