package com.zood.cex.asset.domain;

import java.math.BigDecimal;

public final class AssetAccount {
    private final long userId;
    private final String asset;
    private BigDecimal available;
    private BigDecimal frozen;

    public AssetAccount(long userId, String asset) {
        this.userId = userId;
        this.asset = asset.toUpperCase();
        this.available = BigDecimal.ZERO;
        this.frozen = BigDecimal.ZERO;
    }

    public long userId() {
        return userId;
    }

    public String asset() {
        return asset;
    }

    public BigDecimal available() {
        return available;
    }

    public BigDecimal frozen() {
        return frozen;
    }

    public void credit(BigDecimal amount) {
        requirePositive(amount, "amount");
        available = available.add(amount);
    }

    public void debit(BigDecimal amount) {
        requirePositive(amount, "amount");
        if (available.compareTo(amount) < 0) {
            throw new IllegalArgumentException("insufficient available balance");
        }
        available = available.subtract(amount);
    }

    public void freeze(BigDecimal amount) {
        requirePositive(amount, "amount");
        if (available.compareTo(amount) < 0) {
            throw new IllegalArgumentException("insufficient available balance");
        }
        available = available.subtract(amount);
        frozen = frozen.add(amount);
    }

    public void release(BigDecimal amount) {
        requirePositive(amount, "amount");
        if (frozen.compareTo(amount) < 0) {
            throw new IllegalArgumentException("insufficient frozen balance");
        }
        frozen = frozen.subtract(amount);
        available = available.add(amount);
    }

    public void settleFrozen(BigDecimal amount) {
        requirePositive(amount, "amount");
        if (frozen.compareTo(amount) < 0) {
            throw new IllegalArgumentException("insufficient frozen balance");
        }
        frozen = frozen.subtract(amount);
    }

    private static void requirePositive(BigDecimal amount, String name) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
