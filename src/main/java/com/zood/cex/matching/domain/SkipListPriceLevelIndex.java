package com.zood.cex.matching.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;

final class SkipListPriceLevelIndex implements PriceLevelIndex {
    // 跳表最高层数。32 层已经足够覆盖教学项目和绝大多数内存盘口规模。
    private static final int MAX_LEVEL = 32;
    // 每升一层的概率。0.5 表示越高层节点越少，形成“高速索引层”。
    private static final double PROMOTION_PROBABILITY = 0.5;

    // comparator 决定价格方向：买盘传入倒序，卖盘传入正序。
    private final Comparator<BigDecimal> comparator;
    private final SplittableRandom random = new SplittableRandom();
    // head 是哨兵节点，不代表真实价格，只负责挂住每一层的第一颗节点。
    private final Node head = new Node(null, null, MAX_LEVEL);
    private int level = 1;
    private int size;

    SkipListPriceLevelIndex(Comparator<BigDecimal> comparator) {
        this.comparator = comparator;
    }

    @Override
    public boolean isEmpty() {
        return size == 0;
    }

    @Override
    public PriceLevelEntry firstEntry() {
        Node first = head.next[0];
        return first == null ? null : new PriceLevelEntry(first.price, first.priceLevel);
    }

    @Override
    public BigDecimal firstPrice() {
        Node first = head.next[0];
        return first == null ? null : first.price;
    }

    @Override
    public PriceLevel get(BigDecimal price) {
        Node node = findNode(price);
        return node == null ? null : node.priceLevel;
    }

    @Override
    public PriceLevel getOrCreate(BigDecimal price) {
        // update[i] 记录第 i 层里应该插入位置的前驱节点，插入时直接改这些前驱的 next 指针。
        Node[] update = predecessors(price);
        Node candidate = update[0].next[0];
        if (candidate != null && compare(candidate.price, price) == 0) {
            return candidate.priceLevel;
        }

        // 新价位第一次出现时才创建跳表节点；同价位后续订单只进入 PriceLevel 的 FIFO 队列。
        int nodeLevel = randomLevel();
        if (nodeLevel > level) {
            for (int i = level; i < nodeLevel; i++) {
                update[i] = head;
            }
            level = nodeLevel;
        }

        PriceLevel priceLevel = new PriceLevel(price);
        Node node = new Node(price, priceLevel, nodeLevel);
        for (int i = 0; i < nodeLevel; i++) {
            node.next[i] = update[i].next[i];
            update[i].next[i] = node;
        }
        size++;
        return priceLevel;
    }

    @Override
    public void remove(BigDecimal price) {
        // 删除价格档时，同样先找到每一层的前驱，再把前驱指针跨过待删除节点。
        Node[] update = predecessors(price);
        Node candidate = update[0].next[0];
        if (candidate == null || compare(candidate.price, price) != 0) {
            return;
        }
        for (int i = 0; i < level; i++) {
            if (update[i].next[i] != candidate) {
                break;
            }
            update[i].next[i] = candidate.next[i];
        }
        while (level > 1 && head.next[level - 1] == null) {
            level--;
        }
        size--;
    }

    @Override
    public Iterable<PriceLevelEntry> entries() {
        List<PriceLevelEntry> entries = new ArrayList<>(size);
        Node current = head.next[0];
        while (current != null) {
            entries.add(new PriceLevelEntry(current.price, current.priceLevel));
            current = current.next[0];
        }
        return entries;
    }

    private Node findNode(BigDecimal price) {
        Node current = head;
        // 从最高层开始向右跳；下一跳会超过目标价时下降一层。
        for (int i = level - 1; i >= 0; i--) {
            while (current.next[i] != null && compare(current.next[i].price, price) < 0) {
                current = current.next[i];
            }
        }
        current = current.next[0];
        return current != null && compare(current.price, price) == 0 ? current : null;
    }

    private Node[] predecessors(BigDecimal price) {
        Node[] update = new Node[MAX_LEVEL];
        Node current = head;
        for (int i = level - 1; i >= 0; i--) {
            while (current.next[i] != null && compare(current.next[i].price, price) < 0) {
                current = current.next[i];
            }
            update[i] = current;
        }
        return update;
    }

    private int randomLevel() {
        int nodeLevel = 1;
        // 随机晋升层高：一半节点有第 2 层，四分之一节点有第 3 层，以此类推。
        while (nodeLevel < MAX_LEVEL && random.nextDouble() < PROMOTION_PROBABILITY) {
            nodeLevel++;
        }
        return nodeLevel;
    }

    private int compare(BigDecimal left, BigDecimal right) {
        return comparator.compare(left, right);
    }

    private static final class Node {
        private final BigDecimal price;
        private final PriceLevel priceLevel;
        private final Node[] next;

        private Node(BigDecimal price, PriceLevel priceLevel, int level) {
            this.price = price;
            this.priceLevel = priceLevel;
            this.next = new Node[level];
        }
    }
}
