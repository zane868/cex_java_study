package com.zood.cex.asset.service;

import com.zood.cex.asset.domain.AssetAccount;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class UserAssetService {
    private final Map<String, AssetAccount> accounts = new ConcurrentHashMap<>();

    public AssetAccount account(long userId, String asset) {
        return accounts.computeIfAbsent(key(userId, asset), ignored -> new AssetAccount(userId, asset));
    }

    public Collection<AssetAccount> accounts() {
        return accounts.values();
    }

    public AssetAccount creditDeposit(long userId, String asset, BigDecimal amount) {
        AssetAccount account = account(userId, asset);
        synchronized (account) {
            account.credit(amount);
        }
        return account;
    }

    public AssetAccount withdraw(long userId, String asset, BigDecimal amount) {
        AssetAccount account = account(userId, asset);
        synchronized (account) {
            account.debit(amount);
        }
        return account;
    }

    public AssetAccount freezeForOrder(long userId, String asset, BigDecimal amount) {
        AssetAccount account = account(userId, asset);
        synchronized (account) {
            account.freeze(amount);
        }
        return account;
    }

    public AssetAccount releaseOrderFreeze(long userId, String asset, BigDecimal amount) {
        AssetAccount account = account(userId, asset);
        synchronized (account) {
            account.release(amount);
        }
        return account;
    }

    public AssetAccount settleFrozen(long userId, String asset, BigDecimal amount) {
        AssetAccount account = account(userId, asset);
        synchronized (account) {
            account.settleFrozen(amount);
        }
        return account;
    }

    private static String key(long userId, String asset) {
        return userId + ":" + asset.toUpperCase();
    }
}
