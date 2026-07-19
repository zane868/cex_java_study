package com.zood.cex.matching.marketmaker;

import com.zood.cex.matching.domain.Order;
import com.zood.cex.matching.service.SpotMatchingService;
import com.zood.cex.matching.vo.MatchResult;
import com.zood.cex.matching.vo.OrderRequest;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

@Component
@ConditionalOnProperty(
        prefix = "app.matching.demo-market-maker",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public final class OkxDemoMarketMaker {
    private static final Logger log = LoggerFactory.getLogger(OkxDemoMarketMaker.class);
    private static final String MARKET_MAKER_USER = "demo-okx-market-maker";
    private static final int MIN_PRICE_SCALE = 2;
    private static final int MAX_PRICE_SCALE = 8;

    private final SpotMatchingService matchingService;
    private final ReferenceMarketDataClient marketDataClient;
    private final Map<String, MarketState> markets;
    private final AtomicLong clientOrderIds = new AtomicLong();

    public OkxDemoMarketMaker(
            SpotMatchingService matchingService,
            ReferenceMarketDataClient marketDataClient,
            @Value("${app.matching.demo-market-maker.symbols:${app.matching.demo-market-maker.symbol:ETH-USDT}}") String symbols,
            @Value("${app.matching.demo-market-maker.okx-instrument-ids:${app.matching.demo-market-maker.okx-instrument-id:ETH-USDT}}") String okxInstrumentIds,
            @Value("${app.matching.demo-market-maker.depth-levels:12}") int depthLevels,
            @Value("${app.matching.demo-market-maker.fallback-reference-prices:${app.matching.demo-market-maker.fallback-reference-price:}}") String fallbackReferencePrices
    ) {
        this.matchingService = matchingService;
        this.marketDataClient = marketDataClient;
        this.markets = configuredMarkets(symbols, okxInstrumentIds, depthLevels, fallbackReferencePrices);
        matchingService.startSymbols(this.markets.keySet());
    }

    @Scheduled(
            fixedDelayString = "${app.matching.demo-market-maker.refresh-interval-ms:3000}",
            initialDelayString = "${app.matching.demo-market-maker.initial-delay-ms:1000}"
    )
    public synchronized void refresh() {
        // 各交易对彼此独立；并行拉取可避免一个 OKX 超时串行阻塞其余币种约 5 秒。
        markets.values().parallelStream().forEach(this::refreshMarket);
    }

    public Status status() {
        return markets.values().iterator().next().status;
    }

    public Status status(String symbol) {
        if (symbol == null || symbol.isBlank()) {
            return status();
        }
        MarketState market = markets.get(symbol.toUpperCase());
        return market == null ? Status.disabled(symbol.toUpperCase()) : market.status;
    }

    public List<Status> statuses() {
        return markets.values().stream().map(market -> market.status).toList();
    }

    private void refreshMarket(MarketState market) {
        long cycle = market.cycles.incrementAndGet();
        cleanRecoveredMarketMakerOrders(market);
        try {
            ReferenceMarketDataClient.MarketReferenceQuote quote = marketDataClient.fetchTicker(market.okxInstrumentId);
            market.lastReferenceQuote = quote;
            market.lastReferenceSource = "OKX_PUBLIC_TICKER";
            rebuildBookAndTrade(market, cycle, quote);
            market.status = runningStatus(market, cycle, quote, "OKX_PUBLIC_TICKER", null);
        } catch (RuntimeException exception) {
            ReferenceMarketDataClient.MarketReferenceQuote quote = market.lastReferenceQuote;
            if (quote != null) {
                try {
                    rebuildBookAndTrade(market, cycle, quote);
                    market.status = runningStatus(
                            market,
                            cycle,
                            quote,
                            market.lastReferenceSource,
                            conciseError(exception)
                    );
                    if (cycle == 1 || cycle % 100 == 0) {
                        log.warn("OKX quote unavailable for {}; using {} at {}: {}",
                                market.symbol, market.lastReferenceSource, quote.lastPrice(), conciseError(exception));
                    } else {
                        log.debug("OKX quote unavailable for {}; using {}: {}",
                                market.symbol, market.lastReferenceSource, conciseError(exception));
                    }
                    return;
                } catch (RuntimeException fallbackException) {
                    log.warn("Unable to refresh fallback demo book for {}: {}",
                            market.symbol, conciseError(fallbackException));
                }
            }
            Status previous = market.status;
            market.status = new Status(
                    true,
                    false,
                    market.symbol,
                    "OKX_PUBLIC_TICKER",
                    market.okxInstrumentId,
                    previous.referencePrice(),
                    previous.lastQuoteAt(),
                    previous.lastRefreshAt(),
                    conciseError(exception),
                    market.depthLevels,
                    market.restingOrderIds.size(),
                    cycle
            );
            log.warn("Demo market maker refresh failed for {}: {}", market.symbol, conciseError(exception));
        }
    }

    private Status runningStatus(
            MarketState market,
            long cycle,
            ReferenceMarketDataClient.MarketReferenceQuote quote,
            String source,
            String lastError
    ) {
        return new Status(
                true,
                true,
                market.symbol,
                source,
                quote.instrumentId(),
                quote.lastPrice().toPlainString(),
                quote.exchangeTimestamp(),
                Instant.now(),
                lastError,
                market.depthLevels,
                market.restingOrderIds.size(),
                cycle
        );
    }

    private void cleanRecoveredMarketMakerOrders(MarketState market) {
        if (market.recoveredOrdersCleaned) {
            return;
        }
        for (Long orderId : matchingService.openOrderIdsForUser(market.symbol, MARKET_MAKER_USER)) {
            matchingService.cancel(market.symbol, orderId);
        }
        market.recoveredOrdersCleaned = true;
    }

    private void rebuildBookAndTrade(
            MarketState market,
            long cycle,
            ReferenceMarketDataClient.MarketReferenceQuote quote
    ) {
        PriceBands bands = priceBands(quote);

        cancelRestingOrders(market);
        for (int level = 0; level < market.depthLevels; level++) {
            BigDecimal offset = bands.levelStep().multiply(BigDecimal.valueOf(level));
            BigDecimal bidPrice = bands.bestBid().subtract(offset).setScale(bands.priceScale(), RoundingMode.DOWN);
            BigDecimal askPrice = bands.bestAsk().add(offset).setScale(bands.priceScale(), RoundingMode.UP);
            placeResting(market, OrderRequest.limitBuy(
                    nextClientOrderId(market, "bid"),
                    MARKET_MAKER_USER,
                    market.symbol,
                    bidPrice,
                    quantityFor(cycle, level, 0, quote.lastPrice())
            ));
            placeResting(market, OrderRequest.limitSell(
                    nextClientOrderId(market, "ask"),
                    MARKET_MAKER_USER,
                    market.symbol,
                    askPrice,
                    quantityFor(cycle, level, 11, quote.lastPrice())
            ));
        }

        BigDecimal takerQuantity = takerQuantityFor(cycle, quote.lastPrice());
        OrderRequest taker = cycle % 2 == 0
                ? OrderRequest.marketSell(nextClientOrderId(market, "trade-sell"), MARKET_MAKER_USER, market.symbol, takerQuantity)
                : OrderRequest.marketBuy(nextClientOrderId(market, "trade-buy"), MARKET_MAKER_USER, market.symbol, takerQuantity);
        matchingService.submit(taker.withoutExternalLiquidity());
    }

    @PreDestroy
    public synchronized void shutdown() {
        markets.values().forEach(this::cancelRestingOrders);
    }

    private void placeResting(MarketState market, OrderRequest request) {
        MatchResult result = matchingService.submit(request);
        Order order = result.order();
        if (order.remainingQuantity().signum() > 0) {
            market.restingOrderIds.add(order.orderId());
        }
    }

    private void cancelRestingOrders(MarketState market) {
        for (Long orderId : List.copyOf(market.restingOrderIds)) {
            try {
                matchingService.cancel(market.symbol, orderId);
            } catch (RuntimeException exception) {
                log.debug("Unable to cancel stale demo order {} for {}: {}",
                        orderId, market.symbol, conciseError(exception));
            }
        }
        market.restingOrderIds.clear();
    }

    private static PriceBands priceBands(ReferenceMarketDataClient.MarketReferenceQuote quote) {
        int priceScale = priceScaleFor(quote);
        BigDecimal priceTick = BigDecimal.ONE.movePointLeft(priceScale);
        BigDecimal bestBid = quote.bestBid().setScale(priceScale, RoundingMode.DOWN);
        BigDecimal bestAsk = quote.bestAsk().setScale(priceScale, RoundingMode.UP);
        if (bestBid.compareTo(bestAsk) >= 0) {
            bestBid = quote.lastPrice().subtract(priceTick).setScale(priceScale, RoundingMode.DOWN);
            bestAsk = quote.lastPrice().add(priceTick).setScale(priceScale, RoundingMode.UP);
        }
        BigDecimal levelStep = quote.lastPrice()
                .multiply(new BigDecimal("0.00005"))
                .max(priceTick)
                .setScale(priceScale, RoundingMode.UP);
        return new PriceBands(bestBid, bestAsk, levelStep, priceScale);
    }

    private static int priceScaleFor(ReferenceMarketDataClient.MarketReferenceQuote quote) {
        int scale = Math.max(decimalPlaces(quote.lastPrice()), decimalPlaces(quote.bestBid()));
        scale = Math.max(scale, decimalPlaces(quote.bestAsk()));
        return Math.max(MIN_PRICE_SCALE, Math.min(MAX_PRICE_SCALE, scale));
    }

    private static int decimalPlaces(BigDecimal value) {
        return Math.max(0, value.stripTrailingZeros().scale());
    }

    private static BigDecimal quantityFor(
            long cycle,
            int level,
            int sideOffset,
            BigDecimal referencePrice
    ) {
        long notional = 120 + Math.floorMod(cycle * 41 + level * 73L + sideOffset * 29L, 520);
        return BigDecimal.valueOf(notional).divide(referencePrice, 8, RoundingMode.HALF_UP);
    }

    private static BigDecimal takerQuantityFor(long cycle, BigDecimal referencePrice) {
        long notional = 18 + Math.floorMod(cycle * 7, 28);
        return BigDecimal.valueOf(notional).divide(referencePrice, 8, RoundingMode.HALF_UP);
    }

    private String nextClientOrderId(MarketState market, String prefix) {
        return "okx-demo-" + market.symbol.toLowerCase() + "-" + prefix + "-" + clientOrderIds.incrementAndGet();
    }

    private static Map<String, MarketState> configuredMarkets(
            String symbols,
            String okxInstrumentIds,
            int depthLevels,
            String fallbackReferencePrices
    ) {
        List<String> configuredSymbols = csvValues(symbols);
        List<String> configuredInstruments = csvValues(okxInstrumentIds);
        if (configuredSymbols.isEmpty()) {
            throw new IllegalArgumentException("at least one demo market maker symbol is required");
        }
        if (configuredSymbols.size() != configuredInstruments.size()) {
            throw new IllegalArgumentException("demo market maker symbols and OKX instruments must have the same size");
        }

        List<String> fallbackPrices = fallbackReferencePrices == null || fallbackReferencePrices.isBlank()
                ? List.of()
                : Arrays.stream(fallbackReferencePrices.split(",", -1)).map(String::trim).toList();
        if (!fallbackPrices.isEmpty() && fallbackPrices.size() != configuredSymbols.size()) {
            throw new IllegalArgumentException("fallback prices must be empty or match the configured market count");
        }

        int normalizedDepth = Math.max(3, Math.min(depthLevels, 30));
        Map<String, MarketState> configured = new LinkedHashMap<>();
        for (int index = 0; index < configuredSymbols.size(); index++) {
            String symbol = configuredSymbols.get(index).toUpperCase();
            String instrument = configuredInstruments.get(index).toUpperCase();
            BigDecimal fallbackPrice = fallbackPrices.isEmpty()
                    ? null
                    : parseOptionalPositivePrice(fallbackPrices.get(index));
            MarketState market = new MarketState(symbol, instrument, normalizedDepth, fallbackPrice);
            if (configured.putIfAbsent(symbol, market) != null) {
                throw new IllegalArgumentException("duplicate demo market maker symbol: " + symbol);
            }
        }
        return configured;
    }

    private static List<String> csvValues(String values) {
        if (values == null || values.isBlank()) {
            return List.of();
        }
        return Arrays.stream(values.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .toList();
    }

    private static String conciseError(RuntimeException exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    private static BigDecimal parseOptionalPositivePrice(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        BigDecimal parsed = new BigDecimal(value.trim());
        if (parsed.signum() <= 0) {
            throw new IllegalArgumentException("fallback reference price must be positive");
        }
        return parsed;
    }

    private static ReferenceMarketDataClient.MarketReferenceQuote fallbackQuote(String instrumentId, BigDecimal price) {
        int scale = Math.max(MIN_PRICE_SCALE, Math.min(MAX_PRICE_SCALE, decimalPlaces(price)));
        BigDecimal tick = BigDecimal.ONE.movePointLeft(scale);
        return new ReferenceMarketDataClient.MarketReferenceQuote(
                instrumentId,
                price,
                price.subtract(tick),
                price.add(tick),
                Instant.now()
        );
    }

    private record PriceBands(BigDecimal bestBid, BigDecimal bestAsk, BigDecimal levelStep, int priceScale) {
    }

    private static final class MarketState {
        private final String symbol;
        private final String okxInstrumentId;
        private final int depthLevels;
        private final AtomicLong cycles = new AtomicLong();
        private final List<Long> restingOrderIds = new ArrayList<>();
        private boolean recoveredOrdersCleaned;
        private volatile ReferenceMarketDataClient.MarketReferenceQuote lastReferenceQuote;
        private volatile String lastReferenceSource;
        private volatile Status status;

        private MarketState(
                String symbol,
                String okxInstrumentId,
                int depthLevels,
                BigDecimal fallbackReferencePrice
        ) {
            this.symbol = symbol;
            this.okxInstrumentId = okxInstrumentId;
            this.depthLevels = depthLevels;
            if (fallbackReferencePrice != null) {
                this.lastReferenceQuote = fallbackQuote(okxInstrumentId, fallbackReferencePrice);
                this.lastReferenceSource = "CONFIGURED_FALLBACK";
            }
            this.status = Status.waiting(symbol, okxInstrumentId, depthLevels);
        }
    }

    public record Status(
            boolean enabled,
            boolean running,
            String symbol,
            String source,
            String referenceInstrument,
            String referencePrice,
            Instant lastQuoteAt,
            Instant lastRefreshAt,
            String lastError,
            int depthLevels,
            int restingOrders,
            long cycle
    ) {
        static Status waiting(String symbol, String referenceInstrument, int depthLevels) {
            return new Status(
                    true,
                    false,
                    symbol,
                    "OKX_PUBLIC_TICKER",
                    referenceInstrument,
                    null,
                    null,
                    null,
                    "waiting for first OKX quote",
                    depthLevels,
                    0,
                    0
            );
        }

        public static Status disabled() {
            return disabled("ETH-USDT");
        }

        public static Status disabled(String symbol) {
            return new Status(
                    false,
                    false,
                    symbol,
                    "OKX_PUBLIC_TICKER",
                    symbol,
                    null,
                    null,
                    null,
                    "disabled by configuration",
                    0,
                    0,
                    0
            );
        }
    }
}
