package com.zood.cex.matching.infrastructure.wal;

import com.zood.cex.matching.vo.ModifyOrderRequest;
import com.zood.cex.matching.vo.OrderRequest;
import com.zood.cex.matching.marketmaker.MarketMakerExecution;

import java.util.List;

public interface MatchingWriteAheadLog extends AutoCloseable {
    void appendSubmit(OrderRequest request);

    void appendCancel(long orderId);

    void appendModify(ModifyOrderRequest request);

    void appendExternalRoute(MarketMakerExecution execution);

    void appendExternalFill(MarketMakerExecution execution);

    void appendExternalReject(MarketMakerExecution execution);

    void appendExternalTimeout(MarketMakerExecution execution);

    List<MatchingWalRecord> readAll();

    static MatchingWriteAheadLog noop() {
        return NoopMatchingWriteAheadLog.INSTANCE;
    }

    @Override
    default void close() {
    }
}
