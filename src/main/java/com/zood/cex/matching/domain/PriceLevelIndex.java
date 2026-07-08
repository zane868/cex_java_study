package com.zood.cex.matching.domain;

import java.math.BigDecimal;

interface PriceLevelIndex {
    boolean isEmpty();

    PriceLevelEntry firstEntry();

    BigDecimal firstPrice();

    PriceLevel get(BigDecimal price);

    PriceLevel getOrCreate(BigDecimal price);

    void remove(BigDecimal price);

    Iterable<PriceLevelEntry> entries();
}
