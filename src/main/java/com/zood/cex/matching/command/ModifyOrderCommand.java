package com.zood.cex.matching.command;

import com.zood.cex.matching.vo.ModifyOrderRequest;

import java.util.Objects;

public record ModifyOrderCommand(
        String commandId,
        ModifyOrderRequest request
) implements MatchingCommand {
    public ModifyOrderCommand {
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
