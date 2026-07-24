package com.zood.cex.asset.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class LayerZeroBridgeStateTest {
    @Test
    void mapsSourceVerificationAndDestinationPhasesWithoutPrematureCompletion() {
        assertEquals("SOURCE_SUBMITTED", CrossChainBridgeService.mapState(status(
                "INFLIGHT", "VALIDATING_TX", "WAITING", "WAITING"
        )));
        assertEquals("SOURCE_CONFIRMED", CrossChainBridgeService.mapState(status(
                "INFLIGHT", "SUCCEEDED", "WAITING", "WAITING"
        )));
        assertEquals("DVN_VERIFIED", CrossChainBridgeService.mapState(status(
                "INFLIGHT", "SUCCEEDED", "QUORUM_REACHED", "WAITING"
        )));
        assertEquals("DELIVERED", CrossChainBridgeService.mapState(status(
                "DELIVERED", "SUCCEEDED", "SUCCEEDED", "SUCCEEDED"
        )));
    }

    @Test
    void preservesBlockedAndFailedAsNonSuccessfulTerminalStates() {
        assertEquals("BLOCKED", CrossChainBridgeService.mapState(status(
                "PAYLOAD_STORED", "SUCCEEDED", "SUCCEEDED", "PAYLOAD_STORED"
        )));
        assertEquals("FAILED", CrossChainBridgeService.mapState(status(
                "FAILED", "SUCCEEDED", "SUCCEEDED", "FAILED"
        )));
    }

    private static LayerZeroScanClient.MessageStatus status(
            String message,
            String source,
            String dvn,
            String destination
    ) {
        return new LayerZeroScanClient.MessageStatus(message, source, dvn, destination, null, null);
    }
}
