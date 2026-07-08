package com.zood.cex.matching.marketmaker;

import com.zood.cex.matching.domain.Side;
import com.zood.cex.matching.marketmaker.dto.ExternalOrderRequest;
import com.zood.cex.matching.marketmaker.dto.ExternalOrderResponse;
import com.zood.cex.matching.marketmaker.dto.ExternalQuote;

import java.math.BigDecimal;

public interface MarketMakerAdapter {
    String marketMakerId();

    ExternalQuote getQuote(String symbol, Side quoteSide, BigDecimal quantity);

    ExternalOrderResponse placeExternalOrder(ExternalOrderRequest request);

    ExternalOrderResponse cancelExternalOrder(String externalOrderId);

    boolean isHealthy();
}
