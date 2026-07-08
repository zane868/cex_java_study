package com.zood.cex.asset.service;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TronKeyUtilsTest {
    @Test
    void generatesBase58CheckTronWallet() {
        TronKeyUtils.TronKeyPair keyPair = TronKeyUtils.generate(new SecureRandom());

        byte[] payload = TronKeyUtils.decodeBase58Check(keyPair.address());

        assertEquals(64, keyPair.privateKeyHex().length());
        assertEquals(34, keyPair.address().length());
        assertTrue(keyPair.address().startsWith("T"));
        assertEquals(21, payload.length);
        assertEquals(0x41, payload[0] & 0xff);
    }

    @Test
    void usesEthereumCompatibleAddressPayloadForPrivateKeyOne() {
        TronKeyUtils.TronKeyPair keyPair = TronKeyUtils.fromPrivate(BigInteger.ONE);

        assertArrayEquals(
                HexFormat.of().parseHex("417e5f4552091a69125d5dfcb7b8c2659029395bdf"),
                TronKeyUtils.decodeBase58Check(keyPair.address())
        );
    }
}
