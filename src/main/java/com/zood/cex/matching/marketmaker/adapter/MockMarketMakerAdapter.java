package com.zood.cex.matching.marketmaker.adapter;

import com.zood.cex.matching.domain.Side;
import com.zood.cex.matching.marketmaker.MarketMakerAdapter;
import com.zood.cex.matching.marketmaker.dto.ExternalOrderRequest;
import com.zood.cex.matching.marketmaker.dto.ExternalOrderResponse;
import com.zood.cex.matching.marketmaker.dto.ExternalQuote;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

public final class MockMarketMakerAdapter implements MarketMakerAdapter {
    private final String marketMakerId;
    private final Clock clock;
    private final AtomicLong quoteSequences = new AtomicLong();
    private volatile boolean healthy = true;

    public MockMarketMakerAdapter(String marketMakerId) {
        this(marketMakerId, Clock.systemUTC());
    }

    MockMarketMakerAdapter(String marketMakerId, Clock clock) {
        this.marketMakerId = marketMakerId;
        this.clock = clock;
    }

    @Override
    public String marketMakerId() {
        return marketMakerId;
    }

    @Override
    public ExternalQuote getQuote(String symbol, Side quoteSide, BigDecimal quantity) {
        Instant now = Instant.now(clock);
        BigDecimal price = quoteSide == Side.SELL ? new BigDecimal("100.00") : new BigDecimal("99.50");
        return new ExternalQuote(marketMakerId, symbol, quoteSide, price, quantity, quoteSequences.incrementAndGet(), now, now.plusSeconds(1));
    }

    @Override
    public ExternalOrderResponse placeExternalOrder(ExternalOrderRequest request) {
        if (!healthy) {
            return ExternalOrderResponse.rejected(request, "UNHEALTHY", "mock market maker is unhealthy");
        }
        return ExternalOrderResponse.filled(request, "ext-" + request.clientRequestId());
    }

    @Override
    public ExternalOrderResponse cancelExternalOrder(String externalOrderId) {
        throw new UnsupportedOperationException("mock cancel is not implemented");
    }

    @Override
    public boolean isHealthy() {
        return healthy;
    }

    public void setHealthy(boolean healthy) {
        this.healthy = healthy;
    }
}
