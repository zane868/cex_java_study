package com.zood.cex.matching.marketmaker;

import com.zood.cex.matching.marketmaker.dto.ExternalOrderRequest;
import com.zood.cex.matching.marketmaker.dto.ExternalOrderResponse;

public record MarketMakerExecution(
        MarketMakerRoute route,
        ExternalOrderRequest request,
        ExternalOrderResponse response
) {
}
