package com.zood.cex.matching.infrastructure.wal;

import com.zood.cex.matching.vo.ModifyOrderRequest;
import com.zood.cex.matching.vo.OrderRequest;

public record MatchingWalRecord(
        long walSequence,
        MatchingWalOperation operation,
        OrderRequest orderRequest,
        Long orderId,
        ModifyOrderRequest modifyOrderRequest
) {
    public MatchingWalRecord {
        if (walSequence <= 0) {
            throw new IllegalArgumentException("walSequence must be positive");
        }
        if (operation == MatchingWalOperation.SUBMIT && orderRequest == null) {
            throw new IllegalArgumentException("submit wal record requires orderRequest");
        }
        if (operation == MatchingWalOperation.CANCEL && orderId == null) {
            throw new IllegalArgumentException("cancel wal record requires orderId");
        }
        if (operation == MatchingWalOperation.MODIFY && modifyOrderRequest == null) {
            throw new IllegalArgumentException("modify wal record requires modifyOrderRequest");
        }
    }

    static MatchingWalRecord submit(long walSequence, OrderRequest orderRequest) {
        return new MatchingWalRecord(walSequence, MatchingWalOperation.SUBMIT, orderRequest, null, null);
    }

    static MatchingWalRecord cancel(long walSequence, long orderId) {
        return new MatchingWalRecord(walSequence, MatchingWalOperation.CANCEL, null, orderId, null);
    }

    static MatchingWalRecord modify(long walSequence, ModifyOrderRequest request) {
        return new MatchingWalRecord(walSequence, MatchingWalOperation.MODIFY, null, null, request);
    }

    static MatchingWalRecord external(long walSequence, MatchingWalOperation operation) {
        return new MatchingWalRecord(walSequence, operation, null, null, null);
    }
}
