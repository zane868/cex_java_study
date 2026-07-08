package com.zood.cex.asset.service;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;

final class TronKeyUtils {
    private static final byte MAINNET_AND_NILE_ADDRESS_PREFIX = 0x41;

    private TronKeyUtils() {
    }

    static TronKeyPair generate(SecureRandom secureRandom) {
        return fromPrivate(EvmKeyUtils.generatePrivateKey(secureRandom));
    }

    static TronKeyPair fromPrivate(BigInteger privateKey) {
        byte[] publicKeyBytes = EvmKeyUtils.publicKeyBytes(privateKey);
        byte[] hash = EvmKeyUtils.keccak256(publicKeyBytes);
        byte[] payload = new byte[21];
        payload[0] = MAINNET_AND_NILE_ADDRESS_PREFIX;
        System.arraycopy(hash, 12, payload, 1, 20);
        return new TronKeyPair(EvmKeyUtils.fromPrivate(privateKey).privateKeyHex(), base58Check(payload));
    }

    static byte[] decodeBase58Check(String address) {
        byte[] decoded = Base58.decode(address);
        if (decoded.length < 5) {
            throw new IllegalArgumentException("invalid Tron address");
        }
        byte[] payload = Arrays.copyOf(decoded, decoded.length - 4);
        byte[] checksum = Arrays.copyOfRange(decoded, decoded.length - 4, decoded.length);
        byte[] expected = Arrays.copyOf(doubleSha256(payload), 4);
        if (!Arrays.equals(checksum, expected)) {
            throw new IllegalArgumentException("invalid Tron address checksum");
        }
        return payload;
    }

    static String addressFromHex(String hexAddress) {
        String clean = hexAddress == null ? "" : hexAddress.trim();
        if (clean.startsWith("0x") || clean.startsWith("0X")) {
            clean = clean.substring(2);
        }
        byte[] payload = HexFormat.of().parseHex(clean);
        if (payload.length != 21 || payload[0] != MAINNET_AND_NILE_ADDRESS_PREFIX) {
            throw new IllegalArgumentException("invalid Tron hex address");
        }
        return base58Check(payload);
    }

    static String addressToHex(String address) {
        return HexFormat.of().formatHex(decodeBase58Check(address));
    }

    private static String base58Check(byte[] payload) {
        byte[] checksum = Arrays.copyOf(doubleSha256(payload), 4);
        byte[] encoded = new byte[payload.length + checksum.length];
        System.arraycopy(payload, 0, encoded, 0, payload.length);
        System.arraycopy(checksum, 0, encoded, payload.length, checksum.length);
        return Base58.encode(encoded);
    }

    private static byte[] doubleSha256(byte[] input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return digest.digest(digest.digest(input));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }

    record TronKeyPair(String privateKeyHex, String address) {
    }
}
