package com.zood.cex.matching.vo;

import com.zood.cex.matching.domain.Order;
import com.zood.cex.matching.domain.Trade;
import com.zood.cex.matching.marketmaker.MarketMakerExecution;

import java.util.List;

public record MatchResult(Order order, List<Trade> trades, List<MarketMakerExecution> externalExecutions) {
    public MatchResult(Order order, List<Trade> trades) {
        this(order, trades, List.of());
    }

    public MatchResult withExternalExecution(MarketMakerExecution execution) {
        return new MatchResult(order, trades, List.of(execution));
    }
}
