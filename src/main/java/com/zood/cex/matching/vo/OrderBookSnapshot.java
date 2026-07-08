package com.zood.cex.matching.vo;

import java.util.List;

public record OrderBookSnapshot(String symbol, List<BookLevel> bids, List<BookLevel> asks) {
}
