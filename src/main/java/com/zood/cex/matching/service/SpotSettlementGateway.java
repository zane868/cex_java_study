package com.zood.cex.matching.service;

import com.zood.cex.matching.domain.Order;
import com.zood.cex.matching.vo.MatchResult;

import java.util.Optional;

public interface SpotSettlementGateway {
    void settle(MatchResult result, OrderLookup orderLookup);

    void release(Order order);

    static SpotSettlementGateway noop() {
        return new SpotSettlementGateway() {
            @Override
            public void settle(MatchResult result, OrderLookup orderLookup) {
            }

            @Override
            public void release(Order order) {
            }
        };
    }

    @FunctionalInterface
    interface OrderLookup {
        Optional<Order> find(String symbol, long orderId);
    }
}
