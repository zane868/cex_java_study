package com.zood.cex.matching.service;

public final class MatchingCommandTimeoutException extends RuntimeException {
    public MatchingCommandTimeoutException(String message) {
        super(message);
    }
}
