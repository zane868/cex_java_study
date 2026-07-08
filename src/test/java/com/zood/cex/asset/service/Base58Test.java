package com.zood.cex.asset.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class Base58Test {
    @Test
    void preservesLeadingZeroBytes() {
        byte[] value = {0, 0, 0, 1};

        String encoded = Base58.encode(value);

        assertEquals("1112", encoded);
        assertArrayEquals(value, Base58.decode(encoded));
    }
}
