package com.zood.cex.asset.service;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.NamedParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

final class SolanaKeyUtils {
    private static final String PRIVATE_KEY_PREFIX = "ed25519-pkcs8:";
    private static final int RAW_PUBLIC_KEY_LENGTH = 32;

    private SolanaKeyUtils() {
    }

    static SolanaKeyPair generate(SecureRandom secureRandom) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("Ed25519");
            generator.initialize(NamedParameterSpec.ED25519, secureRandom);
            KeyPair keyPair = generator.generateKeyPair();
            String address = Base58.encode(rawPublicKey(keyPair.getPublic()));
            String privateKeyMaterial = PRIVATE_KEY_PREFIX
                    + Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());
            return new SolanaKeyPair(privateKeyMaterial, address);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("failed to generate Solana Ed25519 key pair", ex);
        }
    }

    static PrivateKey decodePrivateKeyMaterial(String privateKeyMaterial) {
        if (!privateKeyMaterial.startsWith(PRIVATE_KEY_PREFIX)) {
            throw new IllegalArgumentException("unsupported Solana private key format");
        }
        try {
            byte[] encoded = Base64.getDecoder().decode(privateKeyMaterial.substring(PRIVATE_KEY_PREFIX.length()));
            return KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(encoded));
        } catch (GeneralSecurityException ex) {
            throw new IllegalArgumentException("invalid Solana private key material", ex);
        }
    }

    static byte[] rawPublicKey(PublicKey publicKey) {
        byte[] encoded = publicKey.getEncoded();
        if (encoded.length < RAW_PUBLIC_KEY_LENGTH) {
            throw new IllegalArgumentException("invalid Solana public key encoding");
        }
        // Solana 地址就是 Ed25519 原始公钥的 Base58；JDK 给的是 X.509 包装后的公钥。
        return Arrays.copyOfRange(encoded, encoded.length - RAW_PUBLIC_KEY_LENGTH, encoded.length);
    }

    record SolanaKeyPair(String privateKeyMaterial, String address) {
    }
}
