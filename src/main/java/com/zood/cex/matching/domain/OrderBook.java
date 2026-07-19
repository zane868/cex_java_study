package com.zood.cex.matching.domain;

import com.zood.cex.matching.vo.BookLevel;
import com.zood.cex.matching.vo.MatchResult;
import com.zood.cex.matching.vo.ModifyOrderRequest;
import com.zood.cex.matching.vo.OrderBookSnapshot;
import com.zood.cex.matching.vo.OrderRequest;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

public final class OrderBook {
    private final String symbol;
    private final Clock clock;
    private final AtomicLong orderIds;
    private final AtomicLong tradeIds;
    private final AtomicLong sequences;
    private final OrderBookIndexType indexType;
    // bids/asks 只索引“价格档”，不直接存每一笔订单；同价位订单在 PriceLevel 内按 FIFO 排队。
    private final PriceLevelIndex bids;
    private final PriceLevelIndex asks;
    private final Map<Long, Order> openOrders = new HashMap<>();
    private final Map<Long, Order> allOrders = new HashMap<>();
    private final Map<String, Order> ordersByClientOrderKey = new HashMap<>();

    public OrderBook(String symbol) {
        this(symbol, OrderBookIndexType.SKIP_LIST);
    }

    public OrderBook(String symbol, OrderBookIndexType indexType) {
        this(symbol, indexType, Clock.systemUTC(), new AtomicLong(), new AtomicLong(), new AtomicLong());
    }

    OrderBook(String symbol, Clock clock, AtomicLong orderIds, AtomicLong tradeIds, AtomicLong sequences) {
        this(symbol, OrderBookIndexType.SKIP_LIST, clock, orderIds, tradeIds, sequences);
    }

    OrderBook(
            String symbol,
            OrderBookIndexType indexType,
            Clock clock,
            AtomicLong orderIds,
            AtomicLong tradeIds,
            AtomicLong sequences
    ) {
        this.symbol = symbol.toUpperCase();
        this.indexType = indexType;
        this.clock = clock;
        this.orderIds = orderIds;
        this.tradeIds = tradeIds;
        this.sequences = sequences;
        // 买盘需要最高价优先，所以使用倒序；卖盘需要最低价优先，所以使用正序。
        this.bids = createPriceIndex(indexType, Comparator.reverseOrder());
        this.asks = createPriceIndex(indexType, Comparator.naturalOrder());
    }

    public String symbol() {
        return symbol;
    }

    public OrderBookIndexType indexType() {
        return indexType;
    }

    public MatchResult submit(OrderRequest request) {
        return submit(request, false);
    }

    private MatchResult submit(OrderRequest request, boolean replaceExistingClientOrder) {
        if (!symbol.equals(request.symbol())) {
            throw new IllegalArgumentException("request symbol does not match this order book");
        }

        String clientOrderKey = clientOrderKey(request);
        Order existingOrder = ordersByClientOrderKey.get(clientOrderKey);
        if (existingOrder != null && !replaceExistingClientOrder) {
            return new MatchResult(existingOrder, List.of());
        }

        Order taker = new Order(
                orderIds.incrementAndGet(),
                sequences.incrementAndGet(),
                request,
                Instant.now(clock)
        );
        allOrders.put(taker.orderId(), taker);
        ordersByClientOrderKey.put(clientOrderKey, taker);

        if (request.timeInForce() == OrderTimeInForce.POST_ONLY && canCross(taker)) {
            taker.reject();
            return new MatchResult(taker, List.of());
        }

        if (request.timeInForce() == OrderTimeInForce.FOK && !canFullyFill(taker)) {
            taker.reject();
            return new MatchResult(taker, List.of());
        }

        List<Trade> trades = match(taker);

        if (taker.remainingQuantity().signum() > 0) {
            if (taker.type() == OrderType.LIMIT && taker.timeInForce() == OrderTimeInForce.GTC && !taker.allowExternalLiquidity()) {
                addOpenOrder(taker);
                taker.restOnBook();
            } else if (taker.allowExternalLiquidity() && taker.timeInForce() != OrderTimeInForce.POST_ONLY) {
                taker.routeExternal();
            } else {
                taker.cancel();
            }
        }

        return new MatchResult(taker, List.copyOf(trades));
    }

    public Optional<MatchResult> modify(ModifyOrderRequest request) {
        Order existing = openOrders.get(request.orderId());
        if (existing == null || !existing.userId().equals(request.userId()) || !existing.symbol().equals(request.symbol())) {
            return Optional.empty();
        }

        cancel(request.orderId());
        OrderRequest replacement = new OrderRequest(
                existing.clientOrderId(),
                existing.userId(),
                existing.symbol(),
                existing.side(),
                existing.type(),
                existing.timeInForce(),
                request.newPrice(),
                request.newQuantity(),
                existing.allowExternalLiquidity()
        );
        return Optional.of(submit(replacement, true));
    }

    public Optional<Order> cancel(long orderId) {
        Order order = openOrders.remove(orderId);
        if (order == null) {
            return Optional.empty();
        }
        order.cancel();
        removeFromBook(order);
        return Optional.of(order);
    }

    public OrderBookSnapshot snapshot(int depth) {
        return new OrderBookSnapshot(
                symbol,
                levels(bids, depth),
                levels(asks, depth)
        );
    }

    public Optional<Order> findOpenOrder(long orderId) {
        return Optional.ofNullable(openOrders.get(orderId));
    }

    public Optional<Order> findOrder(long orderId) {
        return Optional.ofNullable(allOrders.get(orderId));
    }

    public List<Long> openOrderIdsForUser(String userId) {
        return openOrders.values().stream()
                .filter(order -> order.userId().equals(userId))
                .map(Order::orderId)
                .toList();
    }

    public List<Order> ordersForUser(String userId) {
        return ordersByClientOrderKey.values().stream()
                .filter(order -> order.userId().equals(userId))
                .sorted(Comparator.comparing(Order::createdAt).reversed()
                        .thenComparing(Comparator.comparingLong(Order::orderId).reversed()))
                .toList();
    }

    public Optional<Order> findByClientOrder(OrderRequest request) {
        if (!symbol.equals(request.symbol())) {
            throw new IllegalArgumentException("request symbol does not match this order book");
        }
        return Optional.ofNullable(ordersByClientOrderKey.get(clientOrderKey(request)));
    }

    public void restRemaining(Order order) {
        if (order.remainingQuantity().signum() <= 0 || order.type() != OrderType.LIMIT || order.timeInForce() != OrderTimeInForce.GTC) {
            return;
        }
        addOpenOrder(order);
        order.restOnBook();
    }

    private List<Trade> match(Order taker) {
        List<Trade> trades = new ArrayList<>();
        PriceLevelIndex opposite = taker.side() == Side.BUY ? asks : bids;

        while (taker.remainingQuantity().signum() > 0 && !opposite.isEmpty()) {
            // 跳表表头永远是当前对手盘最优价：买单看最低卖价，卖单看最高买价。
            PriceLevelEntry bestLevel = opposite.firstEntry();
            if (bestLevel == null || !crosses(taker, bestLevel.price())) {
                break;
            }

            PriceLevel level = bestLevel.level();
            // 同一个价格档内部按订单进入顺序撮合，保证“价格优先、时间优先”。
            while (taker.remainingQuantity().signum() > 0 && !level.isEmpty()) {
                Order maker = level.peek();
                if (maker == null) {
                    break;
                }

                BigDecimal matchedQuantity = taker.remainingQuantity().min(maker.remainingQuantity());
                maker.fill(matchedQuantity);
                taker.fill(matchedQuantity);
                level.decrease(matchedQuantity);
                trades.add(new Trade(
                        tradeIds.incrementAndGet(),
                        symbol,
                        taker.orderId(),
                        maker.orderId(),
                        taker.side(),
                        maker.price(),
                        matchedQuantity,
                        Instant.now(clock)
                ));

                if (maker.remainingQuantity().signum() == 0) {
                    level.poll();
                    openOrders.remove(maker.orderId());
                }
            }

            if (level.isEmpty()) {
                // 当前价位的所有订单都成交或取消后，从跳表里删除这个价格档。
                opposite.remove(bestLevel.price());
            }
        }

        return trades;
    }

    private boolean crosses(Order taker, BigDecimal makerPrice) {
        if (taker.type() == OrderType.MARKET) {
            return true;
        }
        return taker.side() == Side.BUY
                ? taker.price().compareTo(makerPrice) >= 0
                : taker.price().compareTo(makerPrice) <= 0;
    }

    private boolean canCross(Order taker) {
        PriceLevelIndex opposite = taker.side() == Side.BUY ? asks : bids;
        if (opposite.isEmpty()) {
            return false;
        }
        return crosses(taker, opposite.firstPrice());
    }

    private boolean canFullyFill(Order taker) {
        BigDecimal available = BigDecimal.ZERO;
        PriceLevelIndex opposite = taker.side() == Side.BUY ? asks : bids;
        for (PriceLevelEntry entry : opposite.entries()) {
            if (!crosses(taker, entry.price())) {
                break;
            }
            available = available.add(entry.level().totalQuantity());
            if (available.compareTo(taker.remainingQuantity()) >= 0) {
                return true;
            }
        }
        return false;
    }

    private void addOpenOrder(Order order) {
        PriceLevelIndex sideBook = order.side() == Side.BUY ? bids : asks;
        sideBook.getOrCreate(order.price()).add(order);
        openOrders.put(order.orderId(), order);
    }

    private void removeFromBook(Order order) {
        PriceLevelIndex sideBook = order.side() == Side.BUY ? bids : asks;
        PriceLevel level = sideBook.get(order.price());
        if (level == null) {
            return;
        }
        level.remove(order.orderId());
        if (level.isEmpty()) {
            sideBook.remove(order.price());
        }
    }

    private List<BookLevel> levels(PriceLevelIndex sideBook, int depth) {
        List<BookLevel> levels = new ArrayList<>();
        for (PriceLevelEntry entry : sideBook.entries()) {
            BigDecimal quantity = entry.level().totalQuantity();
            if (quantity.signum() > 0) {
                levels.add(new BookLevel(entry.price(), quantity));
                if (levels.size() >= depth) {
                    break;
                }
            }
        }
        return List.copyOf(levels);
    }

    private static PriceLevelIndex createPriceIndex(
            OrderBookIndexType indexType,
            Comparator<BigDecimal> comparator
    ) {
        return switch (indexType) {
            case SKIP_LIST -> new SkipListPriceLevelIndex(comparator);
            case RED_BLACK_TREE -> new TreePriceLevelIndex(comparator);
        };
    }

    private String clientOrderKey(OrderRequest request) {
        return request.symbol() + ":" + request.userId() + ":" + request.clientOrderId();
    }
}
