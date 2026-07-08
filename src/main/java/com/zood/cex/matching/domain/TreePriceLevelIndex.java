package com.zood.cex.matching.domain;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

final class TreePriceLevelIndex implements PriceLevelIndex {
    private final TreeMap<BigDecimal, PriceLevel> levels;

    TreePriceLevelIndex(Comparator<BigDecimal> comparator) {
        this.levels = new TreeMap<>(comparator);
    }

    @Override
    public boolean isEmpty() {
        return levels.isEmpty();
    }

    @Override
    public PriceLevelEntry firstEntry() {
        var entry = levels.firstEntry();
        return entry == null ? null : new PriceLevelEntry(entry.getKey(), entry.getValue());
    }

    @Override
    public BigDecimal firstPrice() {
        return levels.firstKey();
    }

    @Override
    public PriceLevel get(BigDecimal price) {
        return levels.get(price);
    }

    @Override
    public PriceLevel getOrCreate(BigDecimal price) {
        return levels.computeIfAbsent(price, PriceLevel::new);
    }

    @Override
    public void remove(BigDecimal price) {
        levels.remove(price);
    }

    @Override
    public Iterable<PriceLevelEntry> entries() {
        return levels.entrySet().stream()
                .map(entry -> new PriceLevelEntry(entry.getKey(), entry.getValue()))
                .toList();
    }
}
