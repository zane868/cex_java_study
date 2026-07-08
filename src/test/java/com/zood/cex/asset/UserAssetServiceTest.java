package com.zood.cex.asset;

import com.zood.cex.asset.domain.AssetAccount;
import com.zood.cex.asset.domain.BlockchainNetwork;
import com.zood.cex.asset.domain.HotWalletAddress;
import com.zood.cex.asset.service.HotWalletService;
import com.zood.cex.asset.service.UserAssetService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UserAssetServiceTest {
    @Test
    void freezesAndReleasesBalancesForOrders() {
        UserAssetService service = new UserAssetService();

        service.creditDeposit(1L, "USDT", bd("1000"));
        service.freezeForOrder(1L, "USDT", bd("250"));
        AssetAccount account = service.releaseOrderFreeze(1L, "USDT", bd("50"));

        assertEquals(bd("800"), account.available());
        assertEquals(bd("200"), account.frozen());
    }

    @Test
    void rejectsWithdrawWhenBalanceIsInsufficient() {
        UserAssetService service = new UserAssetService();

        service.creditDeposit(1L, "BTC", bd("0.1"));

        assertThrows(IllegalArgumentException.class, () -> service.withdraw(1L, "BTC", bd("0.2")));
    }

    @Test
    void assignsHotWalletDepositAddressOncePerUserAssetChain() {
        HotWalletService service = new HotWalletService();
        service.addAddress("USDT", BlockchainNetwork.TRON_NILE, "TXYZ123456789ABCDEFGHJKLMNPQRSTUVW");

        HotWalletAddress first = service.assignDepositAddress(1L, "USDT", BlockchainNetwork.TRON_NILE);
        HotWalletAddress second = service.assignDepositAddress(1L, "USDT", BlockchainNetwork.TRON_NILE);

        assertEquals("TXYZ123456789ABCDEFGHJKLMNPQRSTUVW", first.address());
        assertEquals(BlockchainNetwork.TRON_NILE, first.network());
        assertEquals(first, second);
    }

    @Test
    void supportsSolanaDevnetDepositAddress() {
        HotWalletService service = new HotWalletService();
        service.addAddress("SOL", BlockchainNetwork.SOLANA_DEVNET, "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgM2");

        HotWalletAddress address = service.assignDepositAddress(2L, "SOL", "SOLANA:DEVNET");

        assertEquals(BlockchainNetwork.SOLANA_DEVNET, address.network());
        assertEquals("7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgM2", address.address());
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
