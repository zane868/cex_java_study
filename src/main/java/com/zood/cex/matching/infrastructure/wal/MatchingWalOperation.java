package com.zood.cex.matching.infrastructure.wal;

public enum MatchingWalOperation {
    SUBMIT,
    CANCEL,
    MODIFY,
    EXTERNAL_ROUTE,
    EXTERNAL_FILL,
    EXTERNAL_REJECT,
    EXTERNAL_TIMEOUT
}
