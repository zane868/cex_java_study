package com.zood.cex.asset.service;

import com.zood.cex.asset.domain.BlockchainNetwork;
import com.zood.cex.asset.domain.HotWalletAddress;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;

public final class HotWalletService {
    private final Clock clock;
    private final Map<String, Queue<HotWalletAddress>> availableAddresses = new ConcurrentHashMap<>();
    private final Map<String, HotWalletAddress> userAssignments = new ConcurrentHashMap<>();

    public HotWalletService() {
        this(Clock.systemUTC());
    }

    HotWalletService(Clock clock) {
        this.clock = clock;
    }

    public void addAddress(String asset, String chain, String address) {
        addAddress(asset, BlockchainNetwork.fromChainKey(chain), address);
    }

    public void addAddress(String asset, BlockchainNetwork network, String address) {
        network.validateAddress(address);
        String poolKey = poolKey(asset, network);
        availableAddresses.computeIfAbsent(poolKey, ignored -> new ArrayDeque<>())
                .add(new HotWalletAddress(asset.toUpperCase(), network, address, null, null));
    }

    public HotWalletAddress assignDepositAddress(long userId, String asset, String chain) {
        return assignDepositAddress(userId, asset, BlockchainNetwork.fromChainKey(chain));
    }

    public HotWalletAddress assignDepositAddress(long userId, String asset, BlockchainNetwork network) {
        String assignmentKey = assignmentKey(userId, asset, network);
        HotWalletAddress existing = userAssignments.get(assignmentKey);
        if (existing != null) {
            return existing;
        }

        Queue<HotWalletAddress> pool = availableAddresses.get(poolKey(asset, network));
        if (pool == null) {
            throw new IllegalStateException("no hot wallet address available");
        }
        synchronized (pool) {
            HotWalletAddress address = Optional.ofNullable(pool.poll())
                    .orElseThrow(() -> new IllegalStateException("no hot wallet address available"));
            HotWalletAddress assigned = address.assignTo(userId, Instant.now(clock));
            userAssignments.put(assignmentKey, assigned);
            return assigned;
        }
    }

    public Optional<HotWalletAddress> findDepositAddress(long userId, String asset, String chain) {
        return findDepositAddress(userId, asset, BlockchainNetwork.fromChainKey(chain));
    }

    public Optional<HotWalletAddress> findDepositAddress(long userId, String asset, BlockchainNetwork network) {
        return Optional.ofNullable(userAssignments.get(assignmentKey(userId, asset, network)));
    }

    private static String poolKey(String asset, BlockchainNetwork network) {
        return asset.toUpperCase() + ":" + network.chainKey();
    }

    private static String assignmentKey(long userId, String asset, BlockchainNetwork network) {
        return userId + ":" + poolKey(asset, network);
    }
}
