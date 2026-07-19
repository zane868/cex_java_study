package com.zood.cex.perpetual.service;

import com.zood.cex.matching.marketmaker.ReferenceMarketDataClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class PerpetualPriceService {
    private final ReferenceMarketDataClient marketDataClient;
    private final Duration cacheTtl;
    private final Map<String, CachedQuote> quotes = new ConcurrentHashMap<>();

    public PerpetualPriceService(
            ReferenceMarketDataClient marketDataClient,
            @Value("${app.perpetual.price-cache-ms:1500}") long priceCacheMs
    ) {
        this.marketDataClient = marketDataClient;
        this.cacheTtl = Duration.ofMillis(Math.max(100, priceCacheMs));
    }

    public Quote quote(String instrumentId) {
        String normalized = instrumentId == null ? "" : instrumentId.trim().toUpperCase();
        if (normalized.isBlank()) {
            throw new IllegalArgumentException("instrumentId is required");
        }
        CachedQuote current = quotes.get(normalized);
        Instant now = Instant.now();
        if (current != null && now.isBefore(current.cachedAt().plus(cacheTtl))) {
            return current.quote();
        }
        try {
            ReferenceMarketDataClient.MarketReferenceQuote ticker = marketDataClient.fetchTicker(normalized);
            Quote quote = new Quote(
                    normalized,
                    ticker.lastPrice(),
                    ticker.bestBid(),
                    ticker.bestAsk(),
                    ticker.exchangeTimestamp(),
                    "OKX_PUBLIC_TICKER"
            );
            quotes.put(normalized, new CachedQuote(quote, now));
            return quote;
        } catch (RuntimeException exception) {
            if (current != null) {
                return current.quote();
            }
            throw new IllegalStateException("perpetual reference price is unavailable for " + normalized, exception);
        }
    }

    public record Quote(
            String instrumentId,
            BigDecimal markPrice,
            BigDecimal bestBid,
            BigDecimal bestAsk,
            Instant exchangeTimestamp,
            String source
    ) {
    }

    private record CachedQuote(Quote quote, Instant cachedAt) {
    }
}
