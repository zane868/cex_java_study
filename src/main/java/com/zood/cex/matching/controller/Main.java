package com.zood.cex.matching.controller;

import com.zood.cex.matching.service.TradingPairMatchingService;
import com.zood.cex.matching.vo.MatchResult;
import com.zood.cex.matching.vo.OrderBookSnapshot;
import com.zood.cex.matching.vo.OrderRequest;

import java.math.BigDecimal;

public class Main {
    public static void main(String[] args) {
        String symbol = args.length > 0 ? args[0] : "BTC-USDT";
        TradingPairMatchingService matchingService = new TradingPairMatchingService(symbol);

        matchingService.submit(OrderRequest.limitSell(
                "ask-1",
                "alice",
                symbol,
                new BigDecimal("65000.00"),
                new BigDecimal("0.25")
        ));

        MatchResult result = matchingService.submit(OrderRequest.limitBuy(
                "bid-1",
                "bob",
                symbol,
                new BigDecimal("65100.00"),
                new BigDecimal("0.10")
        ));

        OrderBookSnapshot snapshot = matchingService.snapshot(5);
        System.out.println("matching service symbol = " + matchingService.symbol());
        System.out.println("trades = " + result.trades());
        System.out.println("book = " + snapshot);
    }
}
