package com.zood.cex.matching.controller;

import com.zood.cex.asset.service.SpotAssetSettlementService;
import com.zood.cex.matching.domain.Order;
import com.zood.cex.auth.security.SupabaseUserPrincipal;
import com.zood.cex.matching.domain.OrderTimeInForce;
import com.zood.cex.matching.domain.OrderStatus;
import com.zood.cex.matching.domain.OrderType;
import com.zood.cex.matching.domain.Side;
import com.zood.cex.matching.domain.Trade;
import com.zood.cex.matching.engine.SymbolEngineStats;
import com.zood.cex.matching.marketmaker.OkxDemoMarketMaker;
import com.zood.cex.matching.service.MatchingCommandTimeoutException;
import com.zood.cex.matching.service.SpotMatchingService;
import com.zood.cex.matching.service.SpotSettlementException;
import com.zood.cex.matching.vo.BookLevel;
import com.zood.cex.matching.vo.MatchResult;
import com.zood.cex.matching.vo.OrderBookSnapshot;
import com.zood.cex.matching.vo.OrderRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public final class MatchingController {
    private final SpotMatchingService matchingService;
    private final SpotAssetSettlementService assetSettlementService;
    private final String wukongImWebsocketUrl;
    private final String marketDepthChannel;
    private final ObjectProvider<OkxDemoMarketMaker> demoMarketMakerProvider;

    public MatchingController(
            SpotMatchingService matchingService,
            SpotAssetSettlementService assetSettlementService,
            @Value("${app.wukongim.websocket-url}") String wukongImWebsocketUrl,
            @Value("${app.wukongim.market-depth-channel}") String marketDepthChannel,
            ObjectProvider<OkxDemoMarketMaker> demoMarketMakerProvider
    ) {
        this.matchingService = matchingService;
        this.assetSettlementService = assetSettlementService;
        this.wukongImWebsocketUrl = wukongImWebsocketUrl;
        this.marketDepthChannel = marketDepthChannel;
        this.demoMarketMakerProvider = demoMarketMakerProvider;
    }

    @GetMapping("/health")
    public HealthResponse health() {
        return new HealthResponse("ok", "youtiao-cex-spring-api", Instant.now());
    }

    @GetMapping("/market/snapshot")
    public SnapshotResponse orderBook(
            @RequestParam(name = "symbol", defaultValue = "ETH-USDT") String symbol,
            @RequestParam(name = "depth", defaultValue = "10") int depth
    ) {
        return SnapshotResponse.from(matchingService.snapshot(symbol, depth));
    }

    @GetMapping("/market/trades")
    public List<TradeResponse> recentTrades(
            @RequestParam(name = "symbol", defaultValue = "ETH-USDT") String symbol,
            @RequestParam(name = "limit", defaultValue = "20") int limit
    ) {
        return matchingService.recentTrades(symbol, limit).stream().map(TradeResponse::from).toList();
    }

    @GetMapping("/market/demo-market-maker")
    public OkxDemoMarketMaker.Status demoMarketMakerStatus(
            @RequestParam(name = "symbol", defaultValue = "ETH-USDT") String symbol
    ) {
        OkxDemoMarketMaker marketMaker = demoMarketMakerProvider.getIfAvailable();
        return marketMaker == null ? OkxDemoMarketMaker.Status.disabled(symbol.toUpperCase()) : marketMaker.status(symbol);
    }

    @GetMapping("/market/demo-market-makers")
    public List<OkxDemoMarketMaker.Status> demoMarketMakerStatuses() {
        OkxDemoMarketMaker marketMaker = demoMarketMakerProvider.getIfAvailable();
        return marketMaker == null ? List.of() : marketMaker.statuses();
    }

    @GetMapping("/market/push-config")
    public MarketPushConfigResponse marketPushConfig() {
        return new MarketPushConfigResponse(wukongImWebsocketUrl, marketDepthChannel);
    }

    @GetMapping("/matching/engines")
    public List<SymbolEngineStats> matchingEngines() {
        return matchingService.engineStats();
    }

    @PostMapping("/orders")
    public OrderSubmitResponse submitOrder(@RequestBody SubmitOrderPayload payload, Authentication authentication) {
        validateOrderPayload(payload);
        String userId = authenticatedUserId(authentication);
        OrderType type = payload.type();
        String clientOrderId = "web-" + UUID.randomUUID();
        OrderRequest request = new OrderRequest(
                clientOrderId,
                userId,
                payload.symbol(),
                payload.side(),
                type,
                type == OrderType.LIMIT ? OrderTimeInForce.GTC : OrderTimeInForce.IOC,
                type == OrderType.MARKET ? null : payload.price(),
                payload.quantity(),
                Boolean.TRUE.equals(payload.allowExternalLiquidity())
        );
        BigDecimal marketBuyQuote = type == OrderType.MARKET && payload.side() == Side.BUY
                ? quoteForMarketBuy(matchingService.snapshot(request.symbol(), 1_000), request.quantity())
                : null;
        assetSettlementService.reserve(userId, request, marketBuyQuote);
        try {
            MatchResult result = matchingService.submit(request);
            return OrderSubmitResponse.from(result);
        } catch (SpotSettlementException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            assetSettlementService.releaseReservation(userId, clientOrderId);
            throw exception;
        }
    }

    @GetMapping("/orders")
    public List<OrderResponse> userOrders(
            @RequestParam(name = "state", defaultValue = "ALL") String state,
            @RequestParam(name = "symbol", required = false) String symbol,
            @RequestParam(name = "side", required = false) Side side,
            @RequestParam(name = "type", required = false) OrderType type,
            @RequestParam(name = "limit", defaultValue = "200") int limit,
            Authentication authentication
    ) {
        if (limit <= 0 || limit > 200) {
            throw new IllegalArgumentException("limit must be between 1 and 200");
        }
        String normalizedState = state.trim().toUpperCase();
        if (!List.of("ALL", "OPEN", "HISTORY").contains(normalizedState)) {
            throw new IllegalArgumentException("state must be ALL, OPEN or HISTORY");
        }
        String normalizedSymbol = symbol == null || symbol.isBlank() ? null : symbol.trim().toUpperCase();
        return matchingService.ordersForUser(authenticatedUserId(authentication)).stream()
                .filter(order -> normalizedSymbol == null || order.symbol().equals(normalizedSymbol))
                .filter(order -> side == null || order.side() == side)
                .filter(order -> type == null || order.type() == type)
                .filter(order -> switch (normalizedState) {
                    case "OPEN" -> isOpen(order.status());
                    case "HISTORY" -> !isOpen(order.status());
                    default -> true;
                })
                .limit(limit)
                .map(OrderResponse::from)
                .toList();
    }

    @GetMapping("/account/trading-activity")
    public SpotAssetSettlementService.TradingActivity tradingActivity(
            @RequestParam(name = "symbol", required = false) String symbol,
            @RequestParam(name = "limit", defaultValue = "100") int limit,
            Authentication authentication
    ) {
        if (limit <= 0 || limit > 200) {
            throw new IllegalArgumentException("limit must be between 1 and 200");
        }
        return assetSettlementService.tradingActivity(authenticatedUserId(authentication), symbol, limit);
    }

    @PostMapping("/orders/client/{clientOrderId}/cancel")
    public ResponseEntity<Void> cancelOrderByClientId(
            @PathVariable("clientOrderId") String clientOrderId,
            Authentication authentication
    ) {
        String userId = authenticatedUserId(authentication);
        Optional<Order> liveOrder = matchingService.ordersForUser(userId).stream()
                .filter(order -> order.clientOrderId().equals(clientOrderId))
                .filter(order -> isOpen(order.status()))
                .findFirst();
        if (liveOrder.isPresent()) {
            Order order = liveOrder.get();
            matchingService.cancel(order.symbol(), order.orderId());
        } else {
            assetSettlementService.releaseReservation(userId, clientOrderId);
        }
        return ResponseEntity.noContent().build();
    }

    private void validateOrderPayload(SubmitOrderPayload payload) {
        if (payload == null) {
            throw new IllegalArgumentException("order payload is required");
        }
        if (payload.symbol() == null || payload.symbol().isBlank()) {
            throw new IllegalArgumentException("symbol is required");
        }
        String symbol = payload.symbol().trim().toUpperCase();
        boolean supported = matchingService.engineStats().stream().anyMatch(stats -> stats.symbol().equals(symbol));
        if (!supported) {
            throw new IllegalArgumentException("unsupported symbol: " + symbol);
        }
        if (payload.side() == null) {
            throw new IllegalArgumentException("side is required");
        }
        if (payload.type() == null) {
            throw new IllegalArgumentException("type is required");
        }
        validateDecimal(payload.quantity(), "quantity", true);
        if (payload.type() == OrderType.LIMIT) {
            validateDecimal(payload.price(), "price", true);
        } else if (payload.price() != null) {
            throw new IllegalArgumentException("market order price must be omitted");
        }
    }

    private static void validateDecimal(BigDecimal value, String field, boolean required) {
        if (value == null) {
            if (required) {
                throw new IllegalArgumentException(field + " is required");
            }
            return;
        }
        if (value.signum() <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        if (value.scale() > 12 || value.precision() > 24) {
            throw new IllegalArgumentException(field + " precision is too large");
        }
    }

    static BigDecimal quoteForMarketBuy(OrderBookSnapshot snapshot, BigDecimal quantity) {
        BigDecimal remaining = quantity;
        BigDecimal quote = BigDecimal.ZERO;
        for (BookLevel ask : snapshot.asks()) {
            if (remaining.signum() == 0) {
                break;
            }
            BigDecimal filled = ask.quantity().min(remaining);
            quote = quote.add(ask.price().multiply(filled));
            remaining = remaining.subtract(filled);
        }
        if (remaining.signum() > 0) {
            throw new IllegalArgumentException("market buy has insufficient sell-side liquidity");
        }
        return quote;
    }

    @PostMapping("/orders/{orderId}/cancel")
    public ResponseEntity<OrderResponse> cancelOrder(
            @PathVariable("orderId") long orderId,
            @RequestParam(name = "symbol", defaultValue = "ETH-USDT") String symbol,
            Authentication authentication
    ) {
        String userId = authenticatedUserId(authentication);
        Optional<Order> existing = matchingService.findOpenOrder(symbol, orderId);
        if (existing.isEmpty() || !existing.get().userId().equals(userId)) {
            return ResponseEntity.notFound().build();
        }
        Optional<Order> canceled = matchingService.cancel(symbol, orderId);
        return canceled.map(order -> ResponseEntity.ok(OrderResponse.from(order)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private static String authenticatedUserId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof SupabaseUserPrincipal principal) {
            return principal.userId();
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "authentication required");
    }

    private static boolean isOpen(OrderStatus status) {
        return status == OrderStatus.NEW
                || status == OrderStatus.PARTIALLY_FILLED
                || status == OrderStatus.PARTIALLY_FILLED_INTERNAL
                || status == OrderStatus.PARTIALLY_FILLED_EXTERNAL
                || status == OrderStatus.ROUTING_EXTERNAL;
    }

    @ExceptionHandler(MatchingCommandTimeoutException.class)
    public ResponseEntity<ErrorResponse> matchingCommandTimeout(MatchingCommandTimeoutException exception) {
        return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT)
                .body(new ErrorResponse("MATCHING_TIMEOUT", exception.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> badOrderRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(new ErrorResponse("INVALID_ORDER", exception.getMessage()));
    }

    @ExceptionHandler(SpotSettlementException.class)
    public ResponseEntity<ErrorResponse> settlementFailure(SpotSettlementException exception) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("SETTLEMENT_FAILED", exception.getMessage()));
    }

    public record ErrorResponse(String code, String message) {
    }

    public record HealthResponse(String status, String service, Instant time) {
    }

    public record SubmitOrderPayload(
            String userId,
            String symbol,
            Side side,
            OrderType type,
            BigDecimal price,
            BigDecimal quantity,
            Boolean allowExternalLiquidity
    ) {
    }

    public record MarketPushConfigResponse(String websocketUrl, String depthChannel) {
    }

    public record SnapshotResponse(String symbol, List<LevelResponse> bids, List<LevelResponse> asks) {
        static SnapshotResponse from(OrderBookSnapshot snapshot) {
            return new SnapshotResponse(
                    snapshot.symbol(),
                    snapshot.bids().stream().map(LevelResponse::from).toList(),
                    snapshot.asks().stream().map(LevelResponse::from).toList()
            );
        }
    }

    public record LevelResponse(String price, String quantity) {
        static LevelResponse from(BookLevel level) {
            return new LevelResponse(level.price().toPlainString(), level.quantity().toPlainString());
        }
    }

    public record TradeResponse(
            long tradeId,
            String symbol,
            Side side,
            String price,
            String quantity,
            Instant tradedAt
    ) {
        static TradeResponse from(Trade trade) {
            return new TradeResponse(
                    trade.tradeId(),
                    trade.symbol(),
                    trade.takerSide(),
                    trade.price().toPlainString(),
                    trade.quantity().toPlainString(),
                    trade.tradedAt()
            );
        }
    }

    public record OrderSubmitResponse(OrderResponse order, int internalTrades, int externalExecutions) {
        static OrderSubmitResponse from(MatchResult result) {
            return new OrderSubmitResponse(
                    OrderResponse.from(result.order()),
                    result.trades().size(),
                    result.externalExecutions().size()
            );
        }
    }

    public record OrderResponse(
            long orderId,
            String clientOrderId,
            String userId,
            String symbol,
            Side side,
            OrderType type,
            String price,
            String quantity,
            String filledQuantity,
            String remainingQuantity,
            String status,
            Instant createdAt
    ) {
        static OrderResponse from(Order order) {
            return new OrderResponse(
                    order.orderId(),
                    order.clientOrderId(),
                    order.userId(),
                    order.symbol(),
                    order.side(),
                    order.type(),
                    order.price() == null ? null : order.price().toPlainString(),
                    order.quantity().toPlainString(),
                    order.filledQuantity().toPlainString(),
                    order.remainingQuantity().toPlainString(),
                    order.status().name(),
                    order.createdAt()
            );
        }
    }
}
