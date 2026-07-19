package com.zood.cex.asset.controller;

import com.zood.cex.asset.service.ChainDepositService;
import com.zood.cex.auth.security.SupabaseUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/assets")
@RequiredArgsConstructor
public final class AssetController {
    private final ChainDepositService chainDepositService;

    @GetMapping("/wallets")
    public ChainDepositService.WalletOverview wallets(Authentication authentication) {
        return chainDepositService.walletOverview(principal(authentication));
    }

    @PostMapping("/wallets/bootstrap")
    public ChainDepositService.WalletOverview bootstrapWallets(Authentication authentication) {
        return chainDepositService.walletOverview(principal(authentication));
    }

    @GetMapping("/deposits")
    public List<ChainDepositService.ChainDeposit> deposits(Authentication authentication) {
        return chainDepositService.deposits(principal(authentication));
    }

    @PostMapping("/deposits/simulate")
    public ChainDepositService.ChainDeposit simulateDeposit(
            @RequestBody ChainDepositService.SimulateDepositRequest request,
            Authentication authentication
    ) {
        return chainDepositService.simulateDeposit(principal(authentication), request);
    }

    private static SupabaseUserPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof SupabaseUserPrincipal principal)) {
            throw new IllegalStateException("Supabase login required");
        }
        return principal;
    }
}
