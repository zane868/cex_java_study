package com.zood.cex.matching.marketmaker;

import com.zood.cex.matching.marketmaker.dto.ExternalOrderRequest;
import com.zood.cex.matching.marketmaker.dto.ExternalOrderResponse;

import java.util.Optional;

public final class MarketMakerGateway {
    private final MarketMakerRouter router;
    private final MarketMakerRegistry registry;

    public MarketMakerGateway(MarketMakerRouter router, MarketMakerRegistry registry) {
        this.router = router;
        this.registry = registry;
    }

    public Optional<MarketMakerExecution> execute(RouteRequest request) {
        Optional<MarketMakerRoute> selected = router.selectRoute(request);
        if (selected.isEmpty()) {
            return Optional.empty();
        }
        MarketMakerRoute route = selected.get();
        String clientRequestId = request.symbol().replace("-", "") + "_" + request.orderId() + "_" + route.quoteSeq();
        ExternalOrderRequest externalRequest = new ExternalOrderRequest(
                clientRequestId,
                request.orderId(),
                request.userId(),
                request.symbol(),
                route.marketMakerId(),
                request.userSide(),
                route.price(),
                route.quantity(),
                route.quoteSeq()
        );
        ExternalOrderResponse response = registry.find(route.marketMakerId())
                .orElseThrow(() -> new IllegalStateException("market maker adapter is missing: " + route.marketMakerId()))
                .placeExternalOrder(externalRequest);
        return Optional.of(new MarketMakerExecution(route, externalRequest, response));
    }
}
