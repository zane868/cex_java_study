package com.zood.cex.matching.marketmaker;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class MarketMakerRegistry {
    private final Map<String, MarketMakerAdapter> adapters = new ConcurrentHashMap<>();

    public void register(MarketMakerAdapter adapter) {
        adapters.put(adapter.marketMakerId(), adapter);
    }

    public Optional<MarketMakerAdapter> find(String marketMakerId) {
        return Optional.ofNullable(adapters.get(marketMakerId));
    }

    public Collection<MarketMakerAdapter> all() {
        return adapters.values();
    }
}
