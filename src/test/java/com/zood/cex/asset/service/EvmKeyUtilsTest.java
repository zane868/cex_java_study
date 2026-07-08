package com.zood.cex.asset.service;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EvmKeyUtilsTest {
    @Test
    void derivesKnownEthereumAddressFromPrivateKeyOne() {
        assertEquals(
                "0x7e5f4552091a69125d5dfcb7b8c2659029395bdf",
                EvmKeyUtils.fromPrivate(BigInteger.ONE).address()
        );
    }
}
