package com.zood.cex.matching;

import com.zood.cex.matching.domain.OrderBook;
import com.zood.cex.matching.domain.OrderBookIndexType;
import com.zood.cex.matching.vo.OrderRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkipListPriceLevelIndexTest {
    @Test
    void bidSideKeepsHighestPriceFirst() {
        OrderBook book = new OrderBook("ETH-USDT", OrderBookIndexType.SKIP_LIST);

        book.submit(OrderRequest.limitBuy("bid-100", "alice", "ETH-USDT", bd("100"), bd("1")));
        book.submit(OrderRequest.limitBuy("bid-101", "bob", "ETH-USDT", bd("101"), bd("1")));
        book.submit(OrderRequest.limitBuy("bid-99", "carol", "ETH-USDT", bd("99"), bd("1")));

        assertEquals(bd("101"), book.snapshot(3).bids().getFirst().price());
        assertEquals(bd("100"), book.snapshot(3).bids().get(1).price());
        assertEquals(bd("99"), book.snapshot(3).bids().get(2).price());
    }

    @Test
    void askSideKeepsLowestPriceFirst() {
        OrderBook book = new OrderBook("ETH-USDT", OrderBookIndexType.SKIP_LIST);

        book.submit(OrderRequest.limitSell("ask-100", "alice", "ETH-USDT", bd("100"), bd("1")));
        book.submit(OrderRequest.limitSell("ask-101", "bob", "ETH-USDT", bd("101"), bd("1")));
        book.submit(OrderRequest.limitSell("ask-99", "carol", "ETH-USDT", bd("99"), bd("1")));

        assertEquals(bd("99"), book.snapshot(3).asks().getFirst().price());
        assertEquals(bd("100"), book.snapshot(3).asks().get(1).price());
        assertEquals(bd("101"), book.snapshot(3).asks().get(2).price());
    }

    @Test
    void pricesWithDifferentScaleShareTheSameLevel() {
        OrderBook book = new OrderBook("ETH-USDT", OrderBookIndexType.SKIP_LIST);

        book.submit(OrderRequest.limitSell("ask-1", "alice", "ETH-USDT", bd("100.0"), bd("1")));
        book.submit(OrderRequest.limitSell("ask-2", "bob", "ETH-USDT", bd("100.00"), bd("2")));

        assertEquals(1, book.snapshot(3).asks().size());
        assertEquals(bd("3"), book.snapshot(3).asks().getFirst().quantity());
    }

    @Test
    void removedBestLevelRevealsNextBestPrice() {
        OrderBook book = new OrderBook("ETH-USDT", OrderBookIndexType.SKIP_LIST);
        long bestOrderId = book.submit(OrderRequest.limitSell("ask-99", "alice", "ETH-USDT", bd("99"), bd("1"))).order().orderId();

        book.submit(OrderRequest.limitSell("ask-101", "bob", "ETH-USDT", bd("101"), bd("1")));
        assertTrue(book.cancel(bestOrderId).isPresent());

        assertEquals(bd("101"), book.snapshot(3).asks().getFirst().price());
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
