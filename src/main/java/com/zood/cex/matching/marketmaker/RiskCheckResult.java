package com.zood.cex.matching.marketmaker;

public record RiskCheckResult(boolean allowed, String reason) {
    public static RiskCheckResult pass() {
        return new RiskCheckResult(true, null);
    }

    public static RiskCheckResult rejected(String reason) {
        return new RiskCheckResult(false, reason);
    }
}
