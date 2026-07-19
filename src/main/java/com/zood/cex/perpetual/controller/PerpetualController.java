package com.zood.cex.perpetual.controller;

import com.zood.cex.auth.security.SupabaseUserPrincipal;
import com.zood.cex.matching.domain.OrderTimeInForce;
import com.zood.cex.matching.domain.OrderType;
import com.zood.cex.matching.domain.Side;
import com.zood.cex.perpetual.domain.PositionAction;
import com.zood.cex.perpetual.service.PerpetualTradingService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
import java.util.List;

@RestController
@RequestMapping("/api/perpetual")
public class PerpetualController {
    private final PerpetualTradingService tradingService;

    public PerpetualController(PerpetualTradingService tradingService) {
        this.tradingService = tradingService;
    }

    @GetMapping("/contracts")
    public List<PerpetualTradingService.ContractMarket> contracts() {
        return tradingService.contracts();
    }

    @GetMapping("/ticker")
    public PerpetualTradingService.ContractMarket ticker(
            @RequestParam(name = "symbol", defaultValue = "BTC-USDT-SWAP") String symbol
    ) {
        return tradingService.ticker(symbol);
    }

    @GetMapping("/account")
    public PerpetualTradingService.PerpetualSnapshot account(Authentication authentication) {
        return tradingService.accountSnapshot(authenticatedUserId(authentication));
    }

    @GetMapping("/orders")
    public List<PerpetualTradingService.OrderView> orders(
            @RequestParam(name = "state", defaultValue = "ALL") String state,
            @RequestParam(name = "limit", defaultValue = "100") int limit,
            Authentication authentication
    ) {
        return tradingService.orders(authenticatedUserId(authentication), state, limit);
    }

    @PostMapping("/orders")
    public PerpetualTradingService.OrderView submit(
            @RequestBody SubmitPerpetualOrder payload,
            Authentication authentication
    ) {
        if (payload == null) {
            throw new IllegalArgumentException("order payload is required");
        }
        return tradingService.submit(
                authenticatedUserId(authentication),
                new PerpetualTradingService.NewOrder(
                        payload.clientOrderId(),
                        payload.symbol(),
                        payload.side(),
                        payload.positionAction(),
                        payload.type(),
                        payload.timeInForce(),
                        payload.price(),
                        payload.quantity(),
                        payload.leverage()
                )
        );
    }

    @PostMapping("/orders/{orderId}/cancel")
    public PerpetualTradingService.OrderView cancel(
            @PathVariable("orderId") long orderId,
            Authentication authentication
    ) {
        return tradingService.cancel(authenticatedUserId(authentication), orderId);
    }

    @GetMapping("/fills")
    public List<PerpetualTradingService.FillView> fills(
            @RequestParam(name = "limit", defaultValue = "100") int limit,
            Authentication authentication
    ) {
        return tradingService.fills(authenticatedUserId(authentication), limit);
    }

    @GetMapping("/positions/history")
    public List<PerpetualTradingService.PositionHistoryView> positionHistory(
            @RequestParam(name = "limit", defaultValue = "100") int limit,
            Authentication authentication
    ) {
        return tradingService.positionHistory(authenticatedUserId(authentication), limit);
    }

    @GetMapping("/ledger")
    public List<PerpetualTradingService.LedgerEntryView> ledger(
            @RequestParam(name = "limit", defaultValue = "100") int limit,
            Authentication authentication
    ) {
        return tradingService.ledger(authenticatedUserId(authentication), limit);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> invalidRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(new ErrorResponse("INVALID_PERPETUAL_REQUEST", exception.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> serviceFailure(IllegalStateException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("PERPETUAL_STATE_CONFLICT", exception.getMessage()));
    }

    private static String authenticatedUserId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof SupabaseUserPrincipal principal) {
            return principal.userId();
        }
        throw new IllegalArgumentException("authenticated user is required");
    }

    public record SubmitPerpetualOrder(
            String clientOrderId,
            String symbol,
            Side side,
            PositionAction positionAction,
            OrderType type,
            OrderTimeInForce timeInForce,
            BigDecimal price,
            BigDecimal quantity,
            int leverage
    ) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
