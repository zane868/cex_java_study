package com.zood.cex.matching.event;

import com.zood.cex.matching.marketmaker.dto.ExternalQuote;

import java.time.Instant;

public record ExternalQuoteUpdateEvent(
        String eventId,
        ExternalQuote quote,
        Instant occurredAt
) {
    public static ExternalQuoteUpdateEvent from(ExternalQuote quote) {
        return new ExternalQuoteUpdateEvent(
                "external-quote-" + quote.marketMakerId() + "-" + quote.symbol() + "-" + quote.side() + "-" + quote.quoteSeq(),
                quote,
                Instant.now()
        );
    }
}
