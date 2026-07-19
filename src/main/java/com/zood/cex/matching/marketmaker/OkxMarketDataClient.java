package com.zood.cex.matching.marketmaker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Component
public final class OkxMarketDataClient implements ReferenceMarketDataClient {
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String baseUrl;

    @Autowired
    public OkxMarketDataClient(
            ObjectMapper objectMapper,
            @Value("${app.matching.demo-market-maker.okx-base-url:https://openapi.okx.com}") String baseUrl,
            @Value("${app.matching.demo-market-maker.proxy-host:}") String proxyHost,
            @Value("${app.matching.demo-market-maker.proxy-port:0}") int proxyPort
    ) {
        this(
                createHttpClient(proxyHost, proxyPort),
                objectMapper,
                baseUrl
        );
    }

    OkxMarketDataClient(HttpClient httpClient, ObjectMapper objectMapper, String baseUrl) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
    }

    private static HttpClient createHttpClient(String proxyHost, int proxyPort) {
        HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4));
        if (proxyHost != null && !proxyHost.isBlank() && proxyPort > 0) {
            builder.proxy(ProxySelector.of(new InetSocketAddress(proxyHost.trim(), proxyPort)));
        }
        return builder.build();
    }

    @Override
    public MarketReferenceQuote fetchTicker(String instrumentId) {
        String encodedInstrument = URLEncoder.encode(instrumentId, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/v5/market/ticker?instId=" + encodedInstrument))
                .timeout(Duration.ofSeconds(5))
                .header("Accept", "application/json")
                .header("User-Agent", "youtiao-cex-demo-market-maker/1.0")
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("OKX ticker returned HTTP " + response.statusCode());
            }
            return parseTicker(objectMapper, response.body());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("OKX ticker request interrupted", exception);
        } catch (IOException exception) {
            throw new IllegalStateException("OKX ticker request failed", exception);
        }
    }

    public List<SpotTicker> fetchSpotTickers() {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/v5/market/tickers?instType=SPOT"))
                .timeout(Duration.ofSeconds(5))
                .header("Accept", "application/json")
                .header("User-Agent", "youtiao-cex-public-market/1.0")
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("OKX spot tickers returned HTTP " + response.statusCode());
            }
            return parseSpotTickers(objectMapper, response.body());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("OKX spot tickers request interrupted", exception);
        } catch (IOException exception) {
            throw new IllegalStateException("OKX spot tickers request failed", exception);
        }
    }

    static MarketReferenceQuote parseTicker(ObjectMapper objectMapper, String responseBody) throws IOException {
        JsonNode root = objectMapper.readTree(responseBody);
        if (!"0".equals(root.path("code").asText())) {
            throw new IllegalStateException("OKX ticker rejected request: " + root.path("msg").asText("unknown error"));
        }
        JsonNode ticker = root.path("data").path(0);
        if (ticker.isMissingNode()) {
            throw new IllegalStateException("OKX ticker response contains no data");
        }

        BigDecimal lastPrice = positiveDecimal(ticker, "last");
        BigDecimal bestBid = optionalPositiveDecimal(ticker, "bidPx", lastPrice);
        BigDecimal bestAsk = optionalPositiveDecimal(ticker, "askPx", lastPrice);
        long timestamp = ticker.path("ts").asLong(0L);
        return new MarketReferenceQuote(
                ticker.path("instId").asText(),
                lastPrice,
                bestBid,
                bestAsk,
                timestamp > 0 ? Instant.ofEpochMilli(timestamp) : Instant.now()
        );
    }

    static List<SpotTicker> parseSpotTickers(ObjectMapper objectMapper, String responseBody) throws IOException {
        JsonNode root = objectMapper.readTree(responseBody);
        if (!"0".equals(root.path("code").asText())) {
            throw new IllegalStateException("OKX spot tickers rejected request: " + root.path("msg").asText("unknown error"));
        }
        List<SpotTicker> tickers = new ArrayList<>();
        for (JsonNode ticker : root.path("data")) {
            String instrumentId = ticker.path("instId").asText();
            if (instrumentId.isBlank() || !instrumentId.endsWith("-USDT")) {
                continue;
            }
            BigDecimal lastPrice = optionalPositiveDecimal(ticker, "last");
            BigDecimal open24h = optionalPositiveDecimal(ticker, "open24h");
            if (lastPrice == null || open24h == null) {
                continue;
            }
            long timestamp = ticker.path("ts").asLong(0L);
            tickers.add(new SpotTicker(
                    instrumentId,
                    lastPrice,
                    open24h,
                    optionalPositiveDecimal(ticker, "high24h", lastPrice),
                    optionalPositiveDecimal(ticker, "low24h", lastPrice),
                    optionalDecimal(ticker, "vol24h"),
                    optionalDecimal(ticker, "volCcy24h"),
                    timestamp > 0 ? Instant.ofEpochMilli(timestamp) : Instant.now()
            ));
        }
        return List.copyOf(tickers);
    }

    private static BigDecimal positiveDecimal(JsonNode node, String field) {
        String value = node.path(field).asText();
        if (value.isBlank()) {
            throw new IllegalStateException("OKX ticker is missing " + field);
        }
        BigDecimal parsed = new BigDecimal(value);
        if (parsed.signum() <= 0) {
            throw new IllegalStateException("OKX ticker contains non-positive " + field);
        }
        return parsed;
    }

    private static BigDecimal optionalPositiveDecimal(JsonNode node, String field, BigDecimal fallback) {
        String value = node.path(field).asText();
        if (value.isBlank()) {
            return fallback;
        }
        BigDecimal parsed = new BigDecimal(value);
        return parsed.signum() > 0 ? parsed : fallback;
    }

    private static BigDecimal optionalPositiveDecimal(JsonNode node, String field) {
        String value = node.path(field).asText();
        if (value.isBlank()) {
            return null;
        }
        BigDecimal parsed = new BigDecimal(value);
        return parsed.signum() > 0 ? parsed : null;
    }

    private static BigDecimal optionalDecimal(JsonNode node, String field) {
        String value = node.path(field).asText();
        return value.isBlank() ? BigDecimal.ZERO : new BigDecimal(value);
    }

    public record SpotTicker(
            String instrumentId,
            BigDecimal lastPrice,
            BigDecimal open24h,
            BigDecimal high24h,
            BigDecimal low24h,
            BigDecimal volumeBase,
            BigDecimal volumeQuote,
            Instant exchangeTimestamp
    ) {
    }
}
