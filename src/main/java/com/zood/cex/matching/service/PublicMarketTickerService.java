package com.zood.cex.matching.service;

import com.zood.cex.matching.marketmaker.OkxMarketDataClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public final class PublicMarketTickerService {
    private static final Duration CACHE_TTL = Duration.ofSeconds(3);
    private static final int MAX_SYMBOLS = 30;

    private final OkxMarketDataClient marketDataClient;
    private volatile Cache cache = Cache.empty();

    public PublicMarketTickerService(OkxMarketDataClient marketDataClient) {
        this.marketDataClient = marketDataClient;
    }

    public List<TickerView> tickers(String requestedSymbols) {
        Set<String> symbols = normalizeSymbols(requestedSymbols);
        Map<String, OkxMarketDataClient.SpotTicker> available = currentTickers();
        return symbols.stream()
                .map(available::get)
                .filter(ticker -> ticker != null)
                .map(PublicMarketTickerService::toView)
                .toList();
    }

    private Map<String, OkxMarketDataClient.SpotTicker> currentTickers() {
        Cache snapshot = cache;
        if (snapshot.expiresAt().isAfter(Instant.now())) {
            return snapshot.tickers();
        }
        synchronized (this) {
            snapshot = cache;
            if (snapshot.expiresAt().isAfter(Instant.now())) {
                return snapshot.tickers();
            }
            Map<String, OkxMarketDataClient.SpotTicker> refreshed = marketDataClient.fetchSpotTickers().stream()
                    .collect(Collectors.toUnmodifiableMap(
                            OkxMarketDataClient.SpotTicker::instrumentId,
                            Function.identity(),
                            (left, right) -> right
                    ));
            cache = new Cache(refreshed, Instant.now().plus(CACHE_TTL));
            return refreshed;
        }
    }

    static Set<String> normalizeSymbols(String requestedSymbols) {
        if (requestedSymbols == null || requestedSymbols.isBlank()) {
            throw new IllegalArgumentException("symbols are required");
        }
        LinkedHashSet<String> symbols = Arrays.stream(requestedSymbols.split(","))
                .map(String::trim)
                .filter(symbol -> !symbol.isBlank())
                .map(symbol -> symbol.toUpperCase(Locale.ROOT))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (symbols.isEmpty() || symbols.size() > MAX_SYMBOLS) {
            throw new IllegalArgumentException("symbols must contain between 1 and " + MAX_SYMBOLS + " instruments");
        }
        if (symbols.stream().anyMatch(symbol -> !symbol.matches("[A-Z0-9]{2,15}-USDT"))) {
            throw new IllegalArgumentException("only USDT spot symbols are supported");
        }
        return Collections.unmodifiableSet(symbols);
    }

    private static TickerView toView(OkxMarketDataClient.SpotTicker ticker) {
        BigDecimal changePercent = ticker.lastPrice()
                .subtract(ticker.open24h())
                .multiply(BigDecimal.valueOf(100))
                .divide(ticker.open24h(), 6, RoundingMode.HALF_UP);
        return new TickerView(
                ticker.instrumentId(),
                ticker.lastPrice(),
                ticker.open24h(),
                ticker.high24h(),
                ticker.low24h(),
                ticker.volumeBase(),
                ticker.volumeQuote(),
                changePercent,
                ticker.exchangeTimestamp(),
                "OKX_PUBLIC_SPOT_TICKER"
        );
    }

    private record Cache(Map<String, OkxMarketDataClient.SpotTicker> tickers, Instant expiresAt) {
        private static Cache empty() {
            return new Cache(Map.of(), Instant.EPOCH);
        }
    }

    public record TickerView(
            String symbol,
            BigDecimal lastPrice,
            BigDecimal open24h,
            BigDecimal high24h,
            BigDecimal low24h,
            BigDecimal volumeBase,
            BigDecimal volumeQuote,
            BigDecimal changePercent,
            Instant exchangeTimestamp,
            String source
    ) {
    }
}
