package com.zood.cex.matching.marketmaker;

import com.zood.cex.matching.domain.Side;
import com.zood.cex.matching.marketmaker.dto.ExternalQuote;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class MarketMakerQuoteBook {
    private final Clock clock;
    private final Map<String, Map<Side, Map<String, ExternalQuote>>> quotes = new ConcurrentHashMap<>();

    public MarketMakerQuoteBook() {
        this(Clock.systemUTC());
    }

    MarketMakerQuoteBook(Clock clock) {
        this.clock = clock;
    }

    public void update(ExternalQuote quote) {
        quotes.computeIfAbsent(quote.symbol(), ignored -> new ConcurrentHashMap<>())
                .computeIfAbsent(quote.side(), ignored -> new ConcurrentHashMap<>())
                .put(quote.marketMakerId(), quote);
    }

    public List<ExternalQuote> executableQuotes(RouteRequest request) {
        Side quoteSide = request.userSide() == Side.BUY ? Side.SELL : Side.BUY;
        Instant now = Instant.now(clock);
        return quotes
                .getOrDefault(request.symbol(), Map.of())
                .getOrDefault(quoteSide, Map.of())
                .values()
                .stream()
                .filter(quote -> !quote.isExpired(now))
                .filter(quote -> quote.quantity().signum() > 0)
                .filter(quote -> crosses(request, quote))
                .sorted(comparatorFor(request.userSide()))
                .toList();
    }

    private static boolean crosses(RouteRequest request, ExternalQuote quote) {
        if (request.orderType() == com.zood.cex.matching.domain.OrderType.MARKET || request.limitPrice() == null) {
            return true;
        }
        return request.userSide() == Side.BUY
                ? quote.price().compareTo(request.limitPrice()) <= 0
                : quote.price().compareTo(request.limitPrice()) >= 0;
    }

    private static Comparator<ExternalQuote> comparatorFor(Side userSide) {
        return userSide == Side.BUY
                ? Comparator.comparing(ExternalQuote::price)
                : Comparator.comparing(ExternalQuote::price).reversed();
    }
}
