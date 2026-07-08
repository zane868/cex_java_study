package com.zood.cex.matching.controller;

import com.zood.cex.matching.domain.Order;
import com.zood.cex.auth.security.SupabaseUserPrincipal;
import com.zood.cex.matching.domain.OrderTimeInForce;
import com.zood.cex.matching.domain.OrderType;
import com.zood.cex.matching.domain.Side;
import com.zood.cex.matching.domain.Trade;
import com.zood.cex.matching.engine.SymbolEngineStats;
import com.zood.cex.matching.service.MatchingCommandTimeoutException;
import com.zood.cex.matching.service.SpotMatchingService;
import com.zood.cex.matching.vo.BookLevel;
import com.zood.cex.matching.vo.MatchResult;
import com.zood.cex.matching.vo.OrderBookSnapshot;
import com.zood.cex.matching.vo.OrderRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

@RestController
@RequestMapping("/api")
public final class MatchingController {
    private final SpotMatchingService matchingService;
    private final AtomicLong clientOrderIds = new AtomicLong();
    private final String wukongImWebsocketUrl;
    private final String marketDepthChannel;

    public MatchingController(
            SpotMatchingService matchingService,
            @Value("${app.wukongim.websocket-url}") String wukongImWebsocketUrl,
            @Value("${app.wukongim.market-depth-channel}") String marketDepthChannel
    ) {
        this.matchingService = matchingService;
        this.wukongImWebsocketUrl = wukongImWebsocketUrl;
        this.marketDepthChannel = marketDepthChannel;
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
        String userId = authentication != null && authentication.getPrincipal() instanceof SupabaseUserPrincipal principal
                ? principal.userId()
                : "anonymous";
        OrderType type = payload.type() == null ? OrderType.LIMIT : payload.type();
        OrderRequest request = new OrderRequest(
                "web-" + clientOrderIds.incrementAndGet(),
                userId,
                payload.symbol() == null || payload.symbol().isBlank() ? "ETH-USDT" : payload.symbol(),
                payload.side() == null ? Side.BUY : payload.side(),
                type,
                type == OrderType.LIMIT ? OrderTimeInForce.GTC : OrderTimeInForce.IOC,
                type == OrderType.MARKET ? null : payload.price(),
                payload.quantity(),
                Boolean.TRUE.equals(payload.allowExternalLiquidity())
        );
        MatchResult result = matchingService.submit(request);
        return OrderSubmitResponse.from(result);
    }

    @PostMapping("/orders/{orderId}/cancel")
    public ResponseEntity<OrderResponse> cancelOrder(
            @PathVariable("orderId") long orderId,
            @RequestParam(name = "symbol", defaultValue = "ETH-USDT") String symbol
    ) {
        Optional<Order> canceled = matchingService.cancel(symbol, orderId);
        return canceled.map(order -> ResponseEntity.ok(OrderResponse.from(order)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @ExceptionHandler(MatchingCommandTimeoutException.class)
    public ResponseEntity<ErrorResponse> matchingCommandTimeout(MatchingCommandTimeoutException exception) {
        return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT)
                .body(new ErrorResponse("MATCHING_TIMEOUT", exception.getMessage()));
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
            String status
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
                    order.status().name()
            );
        }
    }
}
