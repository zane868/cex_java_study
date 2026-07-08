package com.zood.cex.asset.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TronChainDepositScannerTest {
    private static final String PRIVATE_KEY_ONE_TRON_HEX = "417e5f4552091a69125d5dfcb7b8c2659029395bdf";
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void detectsTrxTransferToBase58AddressWhenPayloadUsesHexAddress() throws Exception {
        String address = TronKeyUtils.addressFromHex(PRIVATE_KEY_ONE_TRON_HEX);
        JsonNode transaction = objectMapper.readTree("""
                {
                  "txID": "abc",
                  "blockNumber": 100,
                  "block_timestamp": 1710000000000,
                  "ret": [{"contractRet": "SUCCESS"}],
                  "raw_data": {
                    "contract": [{
                      "type": "TransferContract",
                      "parameter": {
                        "value": {
                          "to_address": "%s",
                          "amount": 2500000
                        }
                      }
                    }]
                  }
                }
                """.formatted(PRIVATE_KEY_ONE_TRON_HEX));

        assertEquals(
                BigInteger.valueOf(2_500_000L),
                TronChainDepositScanner.nativeSunDelta(transaction, address)
        );
    }

    @Test
    void ignoresFailedTrxTransfer() throws Exception {
        String address = TronKeyUtils.addressFromHex(PRIVATE_KEY_ONE_TRON_HEX);
        JsonNode transaction = objectMapper.readTree("""
                {
                  "ret": [{"contractRet": "REVERT"}],
                  "raw_data": {
                    "contract": [{
                      "type": "TransferContract",
                      "parameter": {
                        "value": {
                          "to_address": "%s",
                          "amount": 2500000
                        }
                      }
                    }]
                  }
                }
                """.formatted(PRIVATE_KEY_ONE_TRON_HEX));

        assertEquals(BigInteger.ZERO, TronChainDepositScanner.nativeSunDelta(transaction, address));
    }

    @Test
    void scalesSunToTrx() {
        assertEquals(
                new BigDecimal("12.345678"),
                TronChainDepositScanner.scaleSun(BigInteger.valueOf(12_345_678L))
        );
    }

    @Test
    void calculatesBlockConfirmations() {
        assertEquals(19, TronChainDepositScanner.confirmations(118, 100));
        assertEquals(0, TronChainDepositScanner.confirmations(99, 100));
    }
}
