package com.zood.cex.asset.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SolanaChainDepositScannerTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void detectsPositiveLamportDeltaForDepositAddress() throws Exception {
        JsonNode transaction = objectMapper.readTree("""
                {
                  "slot": 100,
                  "meta": {
                    "preBalances": [5000000000, 0],
                    "postBalances": [3999995000, 1000000000]
                  },
                  "transaction": {
                    "message": {
                      "accountKeys": ["payer111", "deposit111"]
                    }
                  }
                }
                """);

        assertEquals(
                BigInteger.valueOf(1_000_000_000L),
                SolanaChainDepositScanner.nativeLamportDelta(transaction, "deposit111")
        );
    }

    @Test
    void ignoresNegativeLamportDeltaForDepositAddress() throws Exception {
        JsonNode transaction = objectMapper.readTree("""
                {
                  "meta": {
                    "preBalances": [2000000000],
                    "postBalances": [1500000000]
                  },
                  "transaction": {
                    "message": {
                      "accountKeys": [{"pubkey": "deposit111"}]
                    }
                  }
                }
                """);

        assertEquals(BigInteger.ZERO, SolanaChainDepositScanner.nativeLamportDelta(transaction, "deposit111"));
    }

    @Test
    void scalesLamportsToSol() {
        assertEquals(
                new BigDecimal("1.250000000"),
                SolanaChainDepositScanner.scaleLamports(BigInteger.valueOf(1_250_000_000L))
        );
    }

    @Test
    void calculatesSlotConfirmations() {
        assertEquals(3, SolanaChainDepositScanner.confirmations(102, 100));
        assertEquals(0, SolanaChainDepositScanner.confirmations(99, 100));
    }
}
