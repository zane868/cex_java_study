package com.zood.cex.matching.service;

import com.zood.cex.matching.domain.Order;
import com.zood.cex.matching.domain.Trade;
import com.zood.cex.matching.vo.MatchResult;
import com.zood.cex.matching.vo.ModifyOrderRequest;
import com.zood.cex.matching.vo.OrderBookSnapshot;
import com.zood.cex.matching.vo.OrderRequest;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class SpotMatchingService {
    private final Map<String, TradingPairMatchingService> services = new ConcurrentHashMap<>();

    public MatchResult submit(OrderRequest request) {
        return service(request.symbol()).submit(request);
    }

    public Optional<Order> cancel(String symbol, long orderId) {
        TradingPairMatchingService service = services.get(symbol.toUpperCase());
        if (service == null) {
            return Optional.empty();
        }
        return service.cancel(orderId);
    }

    public Optional<MatchResult> modify(ModifyOrderRequest request) {
        TradingPairMatchingService service = services.get(request.symbol());
        if (service == null) {
            return Optional.empty();
        }
        return service.modify(request);
    }

    public OrderBookSnapshot snapshot(String symbol, int depth) {
        return service(symbol).snapshot(depth);
    }

    public List<Trade> recentTrades(String symbol, int limit) {
        return service(symbol).recentTrades(limit);
    }

    public TradingPairMatchingService service(String symbol) {
        return services.computeIfAbsent(symbol.toUpperCase(), TradingPairMatchingService::new);
    }
}
