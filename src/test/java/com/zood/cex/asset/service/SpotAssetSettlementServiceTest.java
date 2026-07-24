package com.zood.cex.asset.service;

import com.zood.cex.matching.vo.OrderRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SpotAssetSettlementServiceTest {
    @Test
    void reservesBaseQuantityForSell() {
        assertEquals(
                bd("0.02"),
                SpotAssetSettlementService.reservationAmount(
                        OrderRequest.limitSell("sell", "user", "ETH-USDT", bd("1839.63"), bd("0.02")),
                        null
                )
        );
    }

    @Test
    void reservesLimitPriceTimesQuantityForBuy() {
        assertEquals(
                bd("36.7926"),
                SpotAssetSettlementService.reservationAmount(
                        OrderRequest.limitBuy("buy", "user", "ETH-USDT", bd("1839.63"), bd("0.02")),
                        null
                )
        );
    }

    @Test
    void rejectsMarketBuyWithoutEnoughQuotedLiquidity() {
        assertThrows(
                IllegalArgumentException.class,
                () -> SpotAssetSettlementService.reservationAmount(
                        OrderRequest.marketBuy("buy", "user", "ETH-USDT", bd("0.02")),
                        null
                )
        );
    }

    @Test
    void keepsTrxSpotSettlementOnNileInsteadOfBridgeShasta() {
        SpotAssetSettlementService.AssetLocation location =
                SpotAssetSettlementService.assetLocation("TRX");

        assertEquals("TRX", location.asset());
        assertEquals("TRON", location.chain());
        assertEquals("NILE", location.network());
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
