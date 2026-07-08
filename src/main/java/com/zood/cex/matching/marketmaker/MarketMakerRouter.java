package com.zood.cex.matching.marketmaker;

import com.zood.cex.matching.marketmaker.dto.ExternalQuote;

import java.math.BigDecimal;
import java.util.Optional;

public final class MarketMakerRouter {
    private final MarketMakerQuoteBook quoteBook;
    private final MarketMakerRegistry registry;
    private final MarketMakerRiskManager riskManager;

    public MarketMakerRouter(MarketMakerQuoteBook quoteBook, MarketMakerRegistry registry, MarketMakerRiskManager riskManager) {
        this.quoteBook = quoteBook;
        this.registry = registry;
        this.riskManager = riskManager;
    }

    public Optional<MarketMakerRoute> selectRoute(RouteRequest request) {
        for (ExternalQuote quote : quoteBook.executableQuotes(request)) {
            if (registry.find(quote.marketMakerId()).filter(MarketMakerAdapter::isHealthy).isEmpty()) {
                continue;
            }
            MarketMakerRoute route = new MarketMakerRoute(
                    quote.marketMakerId(),
                    quote.price(),
                    quote.quantity().min(request.remainingQuantity()),
                    quote.quoteSeq(),
                    RoutingStrategy.BEST_PRICE
            );
            if (route.quantity().compareTo(BigDecimal.ZERO) > 0 && riskManager.checkBeforeRoute(request, route).allowed()) {
                return Optional.of(route);
            }
        }
        return Optional.empty();
    }
}
