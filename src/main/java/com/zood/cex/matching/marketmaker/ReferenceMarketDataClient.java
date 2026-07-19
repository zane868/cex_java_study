package com.zood.cex.matching.marketmaker;

import java.math.BigDecimal;
import java.time.Instant;

public interface ReferenceMarketDataClient {
    MarketReferenceQuote fetchTicker(String instrumentId);

    record MarketReferenceQuote(
            String instrumentId,
            BigDecimal lastPrice,
            BigDecimal bestBid,
            BigDecimal bestAsk,
            Instant exchangeTimestamp
    ) {
    }
}
