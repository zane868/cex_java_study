package com.zood.cex.matching.marketmaker.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record ExternalOrderResponse(
        String clientRequestId,
        String externalOrderId,
        String marketMakerId,
        ExternalOrderStatus status,
        BigDecimal fillPrice,
        BigDecimal fillQuantity,
        BigDecimal fee,
        String feeAsset,
        String rejectCode,
        String rejectReason,
        long latencyMs,
        Instant respondedAt
) {
    public ExternalOrderResponse {
        requireText(clientRequestId, "clientRequestId");
        requireText(marketMakerId, "marketMakerId");
        Objects.requireNonNull(status, "status");
        fee = fee == null ? BigDecimal.ZERO : fee;
        respondedAt = respondedAt == null ? Instant.now() : respondedAt;
        if ((status == ExternalOrderStatus.FILLED || status == ExternalOrderStatus.PARTIALLY_FILLED)
                && (fillPrice == null || fillQuantity == null || fillPrice.signum() <= 0 || fillQuantity.signum() <= 0)) {
            throw new IllegalArgumentException("filled external response requires positive fill price and quantity");
        }
    }

    public static ExternalOrderResponse filled(ExternalOrderRequest request, String externalOrderId) {
        return new ExternalOrderResponse(
                request.clientRequestId(),
                externalOrderId,
                request.marketMakerId(),
                ExternalOrderStatus.FILLED,
                request.price(),
                request.quantity(),
                BigDecimal.ZERO,
                null,
                null,
                null,
                0,
                Instant.now()
        );
    }

    public static ExternalOrderResponse rejected(ExternalOrderRequest request, String code, String reason) {
        return new ExternalOrderResponse(
                request.clientRequestId(),
                null,
                request.marketMakerId(),
                ExternalOrderStatus.REJECTED,
                null,
                null,
                BigDecimal.ZERO,
                null,
                code,
                reason,
                0,
                Instant.now()
        );
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
