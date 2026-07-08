package com.zood.cex.matching.marketmaker;

import com.zood.cex.matching.domain.OrderType;
import com.zood.cex.matching.domain.Side;

import java.math.BigDecimal;

public final class BasicMarketMakerRiskManager implements MarketMakerRiskManager {
    @Override
    public RiskCheckResult checkBeforeRoute(RouteRequest request, MarketMakerRoute route) {
        if (route.quantity().compareTo(request.remainingQuantity()) > 0) {
            return RiskCheckResult.rejected("route quantity exceeds remaining quantity");
        }
        if (request.orderType() == OrderType.LIMIT && request.limitPrice() != null) {
            boolean ok = request.userSide() == Side.BUY
                    ? route.price().compareTo(request.limitPrice()) <= 0
                    : route.price().compareTo(request.limitPrice()) >= 0;
            if (!ok) {
                return RiskCheckResult.rejected("market maker quote violates user limit price");
            }
        }
        return RiskCheckResult.pass();
    }
}
