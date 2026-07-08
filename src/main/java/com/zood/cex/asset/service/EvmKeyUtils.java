package com.zood.cex.asset.service;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;

final class EvmKeyUtils {
    private static final BigInteger P = new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16);
    private static final BigInteger N = new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16);
    private static final Point G = new Point(
            new BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16),
            new BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16)
    );
    private static final long[] KECCAK_ROUND_CONSTANTS = {
            0x0000000000000001L, 0x0000000000008082L, 0x800000000000808aL, 0x8000000080008000L,
            0x000000000000808bL, 0x0000000080000001L, 0x8000000080008081L, 0x8000000000008009L,
            0x000000000000008aL, 0x0000000000000088L, 0x0000000080008009L, 0x000000008000000aL,
            0x000000008000808bL, 0x800000000000008bL, 0x8000000000008089L, 0x8000000000008003L,
            0x8000000000008002L, 0x8000000000000080L, 0x000000000000800aL, 0x800000008000000aL,
            0x8000000080008081L, 0x8000000000008080L, 0x0000000080000001L, 0x8000000080008008L
    };
    private static final int[] KECCAK_ROTATION = {
            0, 1, 62, 28, 27,
            36, 44, 6, 55, 20,
            3, 10, 43, 25, 39,
            41, 45, 15, 21, 8,
            18, 2, 61, 56, 14
    };

    private EvmKeyUtils() {
    }

    static EvmKeyPair generate(SecureRandom secureRandom) {
        return fromPrivate(generatePrivateKey(secureRandom));
    }

    static BigInteger generatePrivateKey(SecureRandom secureRandom) {
        BigInteger privateKey;
        do {
            privateKey = new BigInteger(256, secureRandom);
        } while (privateKey.signum() <= 0 || privateKey.compareTo(N) >= 0);
        return privateKey;
    }

    static EvmKeyPair fromPrivate(BigInteger privateKey) {
        byte[] publicKeyBytes = publicKeyBytes(privateKey);
        byte[] hash = keccak256(publicKeyBytes);
        byte[] address = Arrays.copyOfRange(hash, 12, 32);
        return new EvmKeyPair(toHex(privateKey, 32), "0x" + HexFormat.of().formatHex(address));
    }

    static byte[] publicKeyBytes(BigInteger privateKey) {
        if (privateKey.signum() <= 0 || privateKey.compareTo(N) >= 0) {
            throw new IllegalArgumentException("private key is outside secp256k1 range");
        }
        Point publicKey = multiply(G, privateKey);
        return concat(toFixed(publicKey.x(), 32), toFixed(publicKey.y(), 32));
    }

    private static Point multiply(Point point, BigInteger scalar) {
        Point result = Point.infinityPoint();
        Point addend = point;
        for (int i = scalar.bitLength() - 1; i >= 0; i--) {
            result = doublePoint(result);
            if (scalar.testBit(i)) {
                result = add(result, addend);
            }
        }
        return result;
    }

    private static Point add(Point left, Point right) {
        if (left.atInfinity()) {
            return right;
        }
        if (right.atInfinity()) {
            return left;
        }
        if (left.x().equals(right.x())) {
            if (left.y().add(right.y()).mod(P).equals(BigInteger.ZERO)) {
                return Point.infinityPoint();
            }
            return doublePoint(left);
        }
        BigInteger slope = right.y().subtract(left.y())
                .multiply(right.x().subtract(left.x()).mod(P).modInverse(P))
                .mod(P);
        BigInteger x = slope.multiply(slope).subtract(left.x()).subtract(right.x()).mod(P);
        BigInteger y = slope.multiply(left.x().subtract(x)).subtract(left.y()).mod(P);
        return new Point(x, y);
    }

    private static Point doublePoint(Point point) {
        if (point.atInfinity() || point.y().equals(BigInteger.ZERO)) {
            return Point.infinityPoint();
        }
        BigInteger slope = point.x().multiply(point.x()).multiply(BigInteger.valueOf(3))
                .multiply(point.y().multiply(BigInteger.TWO).mod(P).modInverse(P))
                .mod(P);
        BigInteger x = slope.multiply(slope).subtract(point.x().multiply(BigInteger.TWO)).mod(P);
        BigInteger y = slope.multiply(point.x().subtract(x)).subtract(point.y()).mod(P);
        return new Point(x, y);
    }

    static byte[] keccak256(byte[] input) {
        int rate = 136;
        long[] state = new long[25];
        int offset = 0;
        while (input.length - offset >= rate) {
            absorbBlock(state, input, offset, rate);
            keccakF(state);
            offset += rate;
        }
        byte[] block = new byte[rate];
        int remaining = input.length - offset;
        System.arraycopy(input, offset, block, 0, remaining);
        block[remaining] ^= 0x01;
        block[rate - 1] ^= (byte) 0x80;
        absorbBlock(state, block, 0, rate);
        keccakF(state);
        byte[] output = new byte[32];
        for (int i = 0; i < output.length; i++) {
            output[i] = (byte) ((state[i / 8] >>> (8 * (i % 8))) & 0xff);
        }
        return output;
    }

    private static void absorbBlock(long[] state, byte[] block, int offset, int rate) {
        for (int i = 0; i < rate / 8; i++) {
            long lane = 0;
            for (int j = 0; j < 8; j++) {
                lane |= (block[offset + i * 8 + j] & 0xffL) << (8 * j);
            }
            state[i] ^= lane;
        }
    }

    private static void keccakF(long[] a) {
        long[] b = new long[25];
        long[] c = new long[5];
        long[] d = new long[5];
        for (long roundConstant : KECCAK_ROUND_CONSTANTS) {
            for (int x = 0; x < 5; x++) {
                c[x] = a[x] ^ a[x + 5] ^ a[x + 10] ^ a[x + 15] ^ a[x + 20];
            }
            for (int x = 0; x < 5; x++) {
                d[x] = c[(x + 4) % 5] ^ Long.rotateLeft(c[(x + 1) % 5], 1);
            }
            for (int x = 0; x < 5; x++) {
                for (int y = 0; y < 5; y++) {
                    a[x + 5 * y] ^= d[x];
                }
            }
            for (int x = 0; x < 5; x++) {
                for (int y = 0; y < 5; y++) {
                    int source = x + 5 * y;
                    int targetX = y;
                    int targetY = (2 * x + 3 * y) % 5;
                    b[targetX + 5 * targetY] = Long.rotateLeft(a[source], KECCAK_ROTATION[source]);
                }
            }
            for (int x = 0; x < 5; x++) {
                for (int y = 0; y < 5; y++) {
                    a[x + 5 * y] = b[x + 5 * y] ^ ((~b[((x + 1) % 5) + 5 * y]) & b[((x + 2) % 5) + 5 * y]);
                }
            }
            a[0] ^= roundConstant;
        }
    }

    private static byte[] toFixed(BigInteger value, int length) {
        byte[] raw = value.toByteArray();
        byte[] fixed = new byte[length];
        int copyLength = Math.min(raw.length, length);
        System.arraycopy(raw, raw.length - copyLength, fixed, length - copyLength, copyLength);
        return fixed;
    }

    private static String toHex(BigInteger value, int bytes) {
        return HexFormat.of().formatHex(toFixed(value, bytes));
    }

    private static byte[] concat(byte[] left, byte[] right) {
        byte[] result = new byte[left.length + right.length];
        System.arraycopy(left, 0, result, 0, left.length);
        System.arraycopy(right, 0, result, left.length, right.length);
        return result;
    }

    record EvmKeyPair(String privateKeyHex, String address) {
    }

    private record Point(BigInteger x, BigInteger y, boolean atInfinity) {
        private Point(BigInteger x, BigInteger y) {
            this(x, y, false);
        }

        private static Point infinityPoint() {
            return new Point(BigInteger.ZERO, BigInteger.ZERO, true);
        }
    }
}
