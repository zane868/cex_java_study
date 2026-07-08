package com.zood.cex.asset.service;

import java.math.BigInteger;
import java.util.Arrays;

final class Base58 {
    private static final String ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
    private static final BigInteger BASE = BigInteger.valueOf(58);

    private Base58() {
    }

    static String encode(byte[] input) {
        if (input.length == 0) {
            return "";
        }
        int leadingZeros = countLeadingZeros(input);
        BigInteger value = new BigInteger(1, input);
        StringBuilder encoded = new StringBuilder();
        while (value.signum() > 0) {
            BigInteger[] divRem = value.divideAndRemainder(BASE);
            encoded.append(ALPHABET.charAt(divRem[1].intValue()));
            value = divRem[0];
        }
        for (int i = 0; i < leadingZeros; i++) {
            encoded.append(ALPHABET.charAt(0));
        }
        return encoded.reverse().toString();
    }

    static byte[] decode(String input) {
        BigInteger value = BigInteger.ZERO;
        for (int i = 0; i < input.length(); i++) {
            int digit = ALPHABET.indexOf(input.charAt(i));
            if (digit < 0) {
                throw new IllegalArgumentException("invalid base58 character");
            }
            value = value.multiply(BASE).add(BigInteger.valueOf(digit));
        }
        byte[] raw = value.signum() == 0 ? new byte[0] : stripSignByte(value.toByteArray());
        int leadingZeros = 0;
        while (leadingZeros < input.length() && input.charAt(leadingZeros) == ALPHABET.charAt(0)) {
            leadingZeros++;
        }
        byte[] decoded = new byte[leadingZeros + raw.length];
        System.arraycopy(raw, 0, decoded, leadingZeros, raw.length);
        return decoded;
    }

    private static int countLeadingZeros(byte[] input) {
        int leadingZeros = 0;
        while (leadingZeros < input.length && input[leadingZeros] == 0) {
            leadingZeros++;
        }
        return leadingZeros;
    }

    private static byte[] stripSignByte(byte[] raw) {
        if (raw.length > 1 && raw[0] == 0) {
            return Arrays.copyOfRange(raw, 1, raw.length);
        }
        return raw;
    }
}
