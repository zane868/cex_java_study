package com.zood.cex.asset.service;

import org.junit.jupiter.api.Test;

import java.security.PrivateKey;
import java.security.SecureRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SolanaKeyUtilsTest {
    @Test
    void generatesDecodableSolanaWallet() {
        SolanaKeyUtils.SolanaKeyPair keyPair = SolanaKeyUtils.generate(new SecureRandom());

        byte[] rawAddress = Base58.decode(keyPair.address());
        PrivateKey privateKey = SolanaKeyUtils.decodePrivateKeyMaterial(keyPair.privateKeyMaterial());

        assertEquals(32, rawAddress.length);
        assertNotNull(privateKey.getEncoded());
        assertTrue(keyPair.address().matches("[1-9A-HJ-NP-Za-km-z]{32,44}"));
        assertTrue(keyPair.privateKeyMaterial().startsWith("ed25519-pkcs8:"));
    }
}
