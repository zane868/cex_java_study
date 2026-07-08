# 跳表订单簿撮合教学说明

这份文档解释本项目后端现货撮合模块为什么使用跳表、跳表在订单簿里怎么落地，以及一笔订单进入撮合系统后会经历哪些步骤。

## 1. 订单簿要解决什么问题

交易所订单簿有两个方向：

- 买盘 `bids`：用户愿意买的价格，价格越高越优先。
- 卖盘 `asks`：用户愿意卖的价格，价格越低越优先。

撮合时永远从对手盘最优价开始：

- 新买单进来，看卖盘最低价。
- 新卖单进来，看买盘最高价。

所以订单簿核心数据结构要高效支持：

- 快速拿到最优价格档。
- 快速插入一个新价格档。
- 快速删除一个空价格档。
- 顺序遍历若干档生成盘口深度。

![订单簿结构](assets/order-book-structure.svg)

## 2. 本项目的数据结构

本项目把订单簿拆成两层：

```text
OrderBook
  bids: PriceLevelIndex
  asks: PriceLevelIndex

PriceLevelIndex
  price -> PriceLevel

PriceLevel
  FIFO queue<Order>
```

第一层 `PriceLevelIndex` 管价格档。默认实现是项目内置跳表 `SkipListPriceLevelIndex`。

第二层 `PriceLevel` 管同一个价格下的订单队列。同价位订单严格按照进入顺序排队，保证“价格优先、时间优先”。

## 3. 为什么适合用跳表

跳表可以理解成“带快速通道的有序链表”。最底层是一条完整有序链表，上层是抽样出来的快速索引。

查找价格时：

1. 先从最高层向右跳。
2. 发现再跳就越过目标时，向下一层。
3. 重复直到最底层。

![跳表查找路径](assets/skip-list-search.svg)

平均复杂度：

```text
查找价格档: O(log n)
插入价格档: O(log n)
删除价格档: O(log n)
拿最优价:   O(1)
遍历深度:   O(depth)
```

这里的 `n` 是价格档数量，不是订单总数量。真实盘口里同一个价格可能挂很多订单，所以把“价格档”和“订单队列”拆开很重要。

## 4. 买盘和卖盘排序

同一个跳表实现通过不同 comparator 支持两个方向：

```java
this.bids = createPriceIndex(indexType, Comparator.reverseOrder());
this.asks = createPriceIndex(indexType, Comparator.naturalOrder());
```

含义：

- `bids` 使用倒序，最高买价在 `firstEntry()`。
- `asks` 使用正序，最低卖价在 `firstEntry()`。

因此撮合代码不需要分别写“找最高价”和“找最低价”，只要统一取对手盘 `firstEntry()`。

## 5. 一笔订单如何撮合

核心流程在 `OrderBook.submit()` 和 `OrderBook.match()`。

![撮合流程](assets/matching-flow.svg)

步骤：

1. 校验订单交易对是否属于当前订单簿。
2. 创建 taker 订单，并分配递增的 `orderId` 和 `sequence`。
3. 处理特殊时效：
   - `POST_ONLY`：如果会立即吃单，直接拒绝。
   - `FOK`：如果不能全量成交，直接拒绝。
4. 从对手盘跳表拿最优价格档。
5. 判断是否 crossed：
   - 买单价格 `>=` 卖一价，可以成交。
   - 卖单价格 `<=` 买一价，可以成交。
   - 市价单总是可以吃已有流动性。
6. 在当前价格档内按 FIFO 队列逐笔成交。
7. 如果 maker 完全成交，从价格档队列移除。
8. 如果价格档空了，从跳表删除该价位。
9. taker 仍有剩余时：
   - `GTC` 限价单入簿。
   - `IOC` 或市价剩余取消。
   - 允许外部流动性时路由到市商模块。

## 6. 关键代码入口

```text
src/main/java/com/zood/cex/matching/domain/OrderBook.java
src/main/java/com/zood/cex/matching/domain/SkipListPriceLevelIndex.java
src/main/java/com/zood/cex/matching/domain/PriceLevel.java
src/main/java/com/zood/cex/matching/service/TradingPairMatchingService.java
```

`OrderBook` 负责撮合算法。

`SkipListPriceLevelIndex` 负责价格档有序索引。

`PriceLevel` 负责同价位订单 FIFO。

`TradingPairMatchingService` 负责 WAL、事件发布、市商路由等工程边界。

## 7. 跳表节点怎么组织

每个跳表节点代表一个价格档：

```text
Node
  price
  priceLevel
  next[]
```

`next[]` 是多层前向指针。

节点插入时会随机决定层高：

```text
第 1 层: 必有
第 2 层: 约 1/2 概率
第 3 层: 约 1/4 概率
第 4 层: 约 1/8 概率
```

这种随机层高让跳表不用复杂的旋转操作，也能保持接近平衡树的性能。

## 8. 红黑树实现为什么还保留

项目保留了 `TreePriceLevelIndex`，它用 Java `TreeMap` 做红黑树索引。

保留它有两个教学用途：

- 对照跳表和红黑树都能实现有序价格索引。
- 单元测试可以验证两种索引得到相同撮合结果。

测试入口：

```text
src/test/java/com/zood/cex/matching/OrderBookTest.java
src/test/java/com/zood/cex/matching/SkipListPriceLevelIndexTest.java
```

## 9. 课堂练习

可以让同学尝试这些改动：

1. 把 `PROMOTION_PROBABILITY` 从 `0.5` 改成 `0.25`，观察跳表层数变化。
2. 给 `SkipListPriceLevelIndex` 增加一个 `height()` 方法，调试打印当前最高层。
3. 写一个测试：连续插入 100 个买价，确认快照仍然从高到低。
4. 写一个测试：同价位 3 个订单，确认成交顺序是先进先出。
5. 对比 `SKIP_LIST` 和 `RED_BLACK_TREE` 在大量价格档下的快照耗时。

## 10. 注意事项

当前实现已经把“订单簿并发控制”从 `OrderBook synchronized` 升级为更贴近真实交易系统的单交易对 actor 模型。

具体做法：

```text
HTTP 多线程请求
  -> SpotMatchingService 按 symbol 找到 SymbolEngine
  -> 每个 SymbolEngine 一个单线程队列
  -> 队列内串行执行下单 / 撤单 / 改单 / snapshot
  -> TradingPairMatchingService 写 WAL、调用 OrderBook 撮合、发布事件
```

这样 `OrderBook` 本身不需要加锁，它只被所属交易对的 engine 线程访问。好处是：

- 撮合顺序由队列顺序决定，结果确定。
- WAL 写入顺序和订单簿变更顺序一致。
- 快照读取也进入同一队列，不会读到一半修改中的盘口。
- 不同交易对可以并行运行，互不阻塞。
- `symbol:userId:clientOrderId` 具备下单幂等能力，客户端重试不会重复挂单。
- 可以通过 `/api/matching/engines` 观察每个 symbol engine 的队列积压、处理数量、拒绝数量、失败数量、p50/p95/p99 延迟和健康状态。
- API 同步等待撮合结果有超时边界；超时后客户端使用相同 `clientOrderId` 重试，而不是生成新的订单号。

真实交易所通常会继续把热门交易对拆成独立进程或独立分片，例如 `BTC-USDT`、`ETH-USDT`、`SOL-USDT` 分别由不同撮合器负责。这个项目当前已经具备单进程内按交易对分片的教学版结构，并且暴露了基础运行指标。下一步生产化重点会是：命令持久化确认、队列积压告警、下游事件幂等和跨进程分片部署。
