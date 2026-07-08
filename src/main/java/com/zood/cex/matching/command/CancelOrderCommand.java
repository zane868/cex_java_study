package com.zood.cex.matching.command;

public record CancelOrderCommand(
        String commandId,
        String symbol,
        long orderId
) implements MatchingCommand {
    public CancelOrderCommand {
        requireText(commandId, "commandId");
        requireText(symbol, "symbol");
        symbol = symbol.toUpperCase();
        if (orderId <= 0) {
            throw new IllegalArgumentException("orderId must be positive");
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
