package com.zood.cex.matching.command;

public sealed interface MatchingCommand permits PlaceOrderCommand, CancelOrderCommand, ModifyOrderCommand,
        ExternalRouteCommand, ExternalFillCommand, ExternalRejectCommand, ExternalTimeoutCommand {
    String commandId();

    String symbol();
}
