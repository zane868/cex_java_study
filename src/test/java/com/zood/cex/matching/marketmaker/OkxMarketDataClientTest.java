package com.zood.cex.matching.marketmaker;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OkxMarketDataClientTest {
    @Test
    void parsesPublicTickerResponse() throws Exception {
        String response = """
                {
                  "code": "0",
                  "msg": "",
                  "data": [{
                    "instId": "ETH-USDT",
                    "last": "1842.37",
                    "bidPx": "1842.53",
                    "askPx": "1842.54",
                    "ts": "1784343948065"
                  }]
                }
                """;

        ReferenceMarketDataClient.MarketReferenceQuote quote = OkxMarketDataClient.parseTicker(
                new ObjectMapper(),
                response
        );

        assertEquals("ETH-USDT", quote.instrumentId());
        assertEquals(new BigDecimal("1842.37"), quote.lastPrice());
        assertEquals(new BigDecimal("1842.53"), quote.bestBid());
        assertEquals(new BigDecimal("1842.54"), quote.bestAsk());
        assertEquals(Instant.ofEpochMilli(1784343948065L), quote.exchangeTimestamp());
    }

    @Test
    void rejectsFailedOkxResponse() {
        assertThrows(IllegalStateException.class, () -> OkxMarketDataClient.parseTicker(
                new ObjectMapper(),
                "{\"code\":\"50011\",\"msg\":\"Rate limit reached\",\"data\":[]}"
        ));
    }

    @Test
    void parsesPublicSpotTickersWith24HourFields() throws Exception {
        String response = """
                {
                  "code": "0",
                  "msg": "",
                  "data": [
                    {
                      "instId": "BTC-USDT",
                      "last": "64501.1",
                      "open24h": "63200",
                      "high24h": "65000",
                      "low24h": "62500",
                      "vol24h": "12345.67",
                      "volCcy24h": "798765432.1",
                      "ts": "1784343948065"
                    },
                    {
                      "instId": "BTC-USDC",
                      "last": "64500",
                      "open24h": "63200",
                      "ts": "1784343948065"
                    }
                  ]
                }
                """;

        List<OkxMarketDataClient.SpotTicker> tickers = OkxMarketDataClient.parseSpotTickers(
                new ObjectMapper(),
                response
        );

        assertEquals(1, tickers.size());
        assertEquals("BTC-USDT", tickers.getFirst().instrumentId());
        assertEquals(new BigDecimal("64501.1"), tickers.getFirst().lastPrice());
        assertEquals(new BigDecimal("63200"), tickers.getFirst().open24h());
        assertEquals(new BigDecimal("798765432.1"), tickers.getFirst().volumeQuote());
        assertEquals(Instant.ofEpochMilli(1784343948065L), tickers.getFirst().exchangeTimestamp());
    }
}
