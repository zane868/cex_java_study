package com.zood.cex.asset.domain;

import java.time.Instant;

public record HotWalletAddress(
        String asset,
        BlockchainNetwork network,
        String address,
        Long assignedUserId,
        Instant assignedAt
) {
    public HotWalletAddress assignTo(long userId, Instant assignedAt) {
        if (assignedUserId != null && assignedUserId != userId) {
            throw new IllegalStateException("hot wallet address is already assigned");
        }
        return new HotWalletAddress(asset, network, address, userId, assignedAt);
    }
}
