package com.zood.cex.matching.domain;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;

final class PriceLevel {
    private final BigDecimal price;
    // 一个价格档内可能有多笔挂单；ArrayDeque 用来表达同价位 FIFO 时间优先。
    private final Deque<Order> orders = new ArrayDeque<>();
    // 维护聚合数量，生成盘口快照时不需要每次遍历整个订单队列。
    private BigDecimal totalQuantity = BigDecimal.ZERO;

    PriceLevel(BigDecimal price) {
        this.price = price;
    }

    BigDecimal price() {
        return price;
    }

    void add(Order order) {
        orders.addLast(order);
        totalQuantity = totalQuantity.add(order.remainingQuantity());
    }

    Order peek() {
        // 撤单可能发生在队列头部，读取 maker 前先清理掉已取消订单。
        pruneCanceledHead();
        return orders.peekFirst();
    }

    Order poll() {
        Order order = orders.pollFirst();
        if (order != null && order.status() != OrderStatus.CANCELED) {
            totalQuantity = totalQuantity.subtract(order.remainingQuantity());
        }
        return order;
    }

    void decrease(BigDecimal quantity) {
        totalQuantity = totalQuantity.subtract(quantity);
    }

    boolean remove(long orderId) {
        Iterator<Order> iterator = orders.iterator();
        while (iterator.hasNext()) {
            Order order = iterator.next();
            if (order.orderId() == orderId) {
                iterator.remove();
                totalQuantity = totalQuantity.subtract(order.remainingQuantity());
                return true;
            }
        }
        return false;
    }

    BigDecimal totalQuantity() {
        pruneCanceledHead();
        return totalQuantity;
    }

    boolean isEmpty() {
        pruneCanceledHead();
        return orders.isEmpty();
    }

    private void pruneCanceledHead() {
        while (!orders.isEmpty() && orders.peekFirst().status() == OrderStatus.CANCELED) {
            orders.removeFirst();
        }
    }
}
