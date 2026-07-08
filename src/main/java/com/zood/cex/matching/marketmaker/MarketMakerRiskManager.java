package com.zood.cex.matching.marketmaker;

public interface MarketMakerRiskManager {
    RiskCheckResult checkBeforeRoute(RouteRequest request, MarketMakerRoute route);

    static MarketMakerRiskManager allowAll() {
        return (request, route) -> RiskCheckResult.pass();
    }
}
