package com.zood.cex.asset.controller;

import com.zood.cex.asset.service.CrossChainBridgeService;
import com.zood.cex.auth.security.SupabaseUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/bridge")
@RequiredArgsConstructor
public final class CrossChainBridgeController {
    private final CrossChainBridgeService bridgeService;

    @GetMapping("/routes")
    public List<CrossChainBridgeService.BridgeRoute> routes(Authentication authentication) {
        principal(authentication);
        return bridgeService.routes();
    }

    @GetMapping("/deployments")
    public List<CrossChainBridgeService.ProtocolDeployment> deployments(Authentication authentication) {
        principal(authentication);
        return bridgeService.deployments();
    }

    @GetMapping("/transfers")
    public List<CrossChainBridgeService.BridgeTransfer> transfers(
            @RequestParam(name = "limit", defaultValue = "50") int limit,
            Authentication authentication
    ) {
        return bridgeService.transfers(principal(authentication), limit);
    }

    @PostMapping("/quote")
    public CrossChainBridgeService.BridgeQuote quote(
            @RequestBody CrossChainBridgeService.BridgeRequest request,
            Authentication authentication
    ) {
        return bridgeService.quote(principal(authentication), request);
    }

    @PostMapping("/transfers")
    public CrossChainBridgeService.BridgeTransfer transfer(
            @RequestBody CrossChainBridgeService.BridgeRequest request,
            Authentication authentication
    ) {
        return bridgeService.transfer(principal(authentication), request);
    }

    @PostMapping("/faucet/sepolia")
    public CrossChainBridgeService.FaucetClaim claimSepoliaTestTokens(Authentication authentication) {
        return bridgeService.claimSepoliaTestTokens(principal(authentication));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<BridgeError> invalidRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(new BridgeError("INVALID_BRIDGE_REQUEST", exception.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<BridgeError> invalidState(IllegalStateException exception) {
        return ResponseEntity.unprocessableEntity().body(new BridgeError("BRIDGE_STATE_ERROR", exception.getMessage()));
    }

    private static SupabaseUserPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof SupabaseUserPrincipal principal)) {
            throw new IllegalStateException("Supabase login required");
        }
        return principal;
    }

    public record BridgeError(String code, String message) {
    }
}
