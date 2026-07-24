package com.zood.cex.asset.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

@Component
public final class LayerZeroScanClient {
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String baseUrl;

    public LayerZeroScanClient(
            ObjectMapper objectMapper,
            @Value("${app.bridge.layerzero.scan-api-url:https://scan-testnet.layerzero-api.com/v1}") String baseUrl,
            @Value("${app.bridge.layerzero.scan-timeout-seconds:15}") long timeoutSeconds
    ) {
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(2, timeoutSeconds)))
                .build();
    }

    public MessageStatus bySourceTransaction(String transactionHash) {
        String encoded = URLEncoder.encode(transactionHash, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/messages/tx/" + encoded))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) {
                return null;
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("LayerZero Scan returned HTTP " + response.statusCode());
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode message = root.path("data").isArray() && !root.path("data").isEmpty()
                    ? root.path("data").get(0)
                    : null;
            if (message == null || message.isMissingNode()) {
                return null;
            }
            return new MessageStatus(
                    text(message, "status", "name"),
                    text(message, "source", "status"),
                    text(message, "verification", "dvn", "status"),
                    text(message, "destination", "status"),
                    firstText(
                            text(message, "guid"),
                            text(message, "pathway", "guid")
                    ),
                    firstText(
                            text(message, "destination", "tx", "txHash"),
                            text(message, "destination", "tx", "hash")
                    )
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("LayerZero Scan request was interrupted", exception);
        } catch (Exception exception) {
            throw new IllegalStateException("LayerZero Scan lookup failed", exception);
        }
    }

    private static String text(JsonNode node, String... path) {
        JsonNode current = node;
        for (String segment : path) {
            current = current.path(segment);
        }
        return current.isTextual() && !current.asText().isBlank() ? current.asText() : null;
    }

    private static String firstText(String first, String second) {
        return first == null ? second : first;
    }

    public record MessageStatus(
            String messageStatus,
            String sourceStatus,
            String dvnStatus,
            String destinationStatus,
            String guid,
            String destinationTransactionHash
    ) {
    }
}
