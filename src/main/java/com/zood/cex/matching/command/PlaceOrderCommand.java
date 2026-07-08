package com.zood.cex.matching.command;

import com.zood.cex.matching.vo.OrderRequest;

import java.util.Objects;

public record PlaceOrderCommand(
        String commandId,
        OrderRequest request
) implements MatchingCommand {
    public PlaceOrderCommand {
        requireText(commandId, "commandId");
        Objects.requireNonNull(request, "request");
    }

    @Override
    public String symbol() {
        return request.symbol();
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
