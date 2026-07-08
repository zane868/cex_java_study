package com.zood.cex.matching.domain;

public enum OrderTimeInForce {
    // Good-Til-Canceled: unmatched LIMIT quantity stays on the book as an open order.
    GTC,
    // Immediate-Or-Cancel: match now, then cancel any remaining quantity.
    IOC,
    // Fill-Or-Kill: fill the full quantity immediately or reject/cancel the whole order.
    FOK,
    // Maker-only LIMIT order: reject if it would match immediately.
    POST_ONLY
}
