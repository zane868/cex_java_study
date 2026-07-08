package com.zood.cex.matching.infrastructure.wal;

import com.zood.cex.matching.vo.ModifyOrderRequest;
import com.zood.cex.matching.vo.OrderRequest;
import com.zood.cex.matching.marketmaker.MarketMakerExecution;

import java.util.List;

enum NoopMatchingWriteAheadLog implements MatchingWriteAheadLog {
    INSTANCE;

    @Override
    public void appendSubmit(OrderRequest request) {
    }

    @Override
    public void appendCancel(long orderId) {
    }

    @Override
    public void appendModify(ModifyOrderRequest request) {
    }

    @Override
    public void appendExternalRoute(MarketMakerExecution execution) {
    }

    @Override
    public void appendExternalFill(MarketMakerExecution execution) {
    }

    @Override
    public void appendExternalReject(MarketMakerExecution execution) {
    }

    @Override
    public void appendExternalTimeout(MarketMakerExecution execution) {
    }

    @Override
    public List<MatchingWalRecord> readAll() {
        return List.of();
    }
}
