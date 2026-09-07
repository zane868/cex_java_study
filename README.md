# 油条 CEX 教学版现货交易所

[![Java](https://img.shields.io/badge/Java-21-orange.svg)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![Frontend](https://img.shields.io/badge/UmiJS-React-blue.svg)](https://umijs.org/)
[![PRs Welcome](https://img.shields.io/badge/PRs-welcome-brightgreen.svg)](#参与贡献)

这是一个中心化交易所现货撮合教学项目。后端使用 Spring Boot + PostgreSQL/Supabase，前端使用 UmiJS/React，重点演示 **现货撮合、订单簿、余额冻结、链上充值、RabbitMQ 事件投递、WAL 恢复和行情推送** 这些 CEX 核心链路。

测试环境：[https://cex.zood.work/](https://cex.zood.work/)


项目不是交易所生产系统，但代码尽量按真实业务边界组织：撮合结果要确定，账本变化要可追踪，链上充值要幂等，前端登录态由 Supabase Auth 承担。

## 项目愿景

在一个能本地跑起来的教学仓库里，讲清楚交易所后端的几个关键问题：

- 订单如何进入单交易对撮合器。
- 买盘、卖盘如何用跳表维护最优价格。
- 限价单、市价单、IOC/FOK/POST_ONLY 如何处理。
- 挂单、成交、撤单、改单如何影响订单状态。
- 用户资产如何冻结、解冻和结算。
- Sepolia / Base Sepolia / Solana Devnet / Tron Nile 充值如何被扫描并入账。
- 事件如何通过 Outbox 和 RabbitMQ 推给下游。
- 行情如何通过 WuKongIM 推送给前端。

## 快速入门

### 环境要求

- Java 21
- Maven 3.9+
- Node.js 18+
- PostgreSQL，默认连接 Supabase Postgres
- 可选：RabbitMQ、WuKongIM、EVM/Solana/Tron 测试网 RPC

### 后端运行

```bash
mvn test
mvn spring-boot:run
```

默认后端端口：

```text
http://localhost:12306
```

健康检查：

```bash
curl http://localhost:12306/api/health
```

### 前端运行

```bash
cd web
npm install
npm run dev
```

常用页面：

| 页面 | 说明 |
| :--- | :--- |
| `/trade` | 现货交易台，限价单/市价单、盘口、成交 |
| `/assets` | 资产总览和充值记录 |
| `/solana` | Solana Devnet 充值页 |
| `/tron` | Tron Nile 充值页 |
| `/orders` | 订单列表教学页 |

### 常用环境变量

不要把生产密钥写进仓库。教学本地可以用 `.env` 或 shell 环境变量覆盖。

```bash
DB_URL=jdbc:postgresql://db.<project-ref>.supabase.co:5432/postgres?sslmode=require
DB_USERNAME=postgres
DB_PASSWORD=your-password

SUPABASE_PROJECT_REF=your-project-ref
SUPABASE_URL=https://your-project-ref.supabase.co
SUPABASE_PUBLISHABLE_KEY=sb_publishable_xxx
SUPABASE_JWT_ISSUER=https://your-project-ref.supabase.co/auth/v1
SUPABASE_JWKS_URL=https://your-project-ref.supabase.co/auth/v1/.well-known/jwks.json

WALLET_AES_KEY_BASE64=32字节随机密钥base64
CHAIN_SCANNER_ENABLED=true

EVM_SEPOLIA_RPC_URL=https://...
EVM_BASE_SEPOLIA_RPC_URL=https://...
SOLANA_DEVNET_RPC_URL=https://api.devnet.solana.com
TRON_NILE_API_URL=https://nile.trongrid.io
TRONGRID_API_KEY=optional

WUKONGIM_WS_URL=wss://im.zood.work/ws
```

数据库迁移由项目内置 `SchemaMigrationRunner` 自动执行，SQL 位于 `src/main/resources/db/migration/`。

## 项目结构

| 目录/文件 | 说明 |
| :--- | :--- |
| `src/main/java/com/zood/cex/YoutiaoCexApplication.java` | Spring Boot 入口 |
| `src/main/resources/application.yaml` | 后端配置，含 Supabase、RabbitMQ、扫链、WuKongIM |
| `src/main/resources/db/migration/` | PostgreSQL/Supabase 表结构、RLS、种子数据 |
| `src/main/java/com/zood/cex/matching/` | 现货撮合核心：订单簿、跳表、WAL、市商、事件 |
| `src/main/java/com/zood/cex/asset/` | 用户资产、托管钱包、三链充值扫描 |
| `src/main/java/com/zood/cex/auth/` | Supabase JWT 鉴权和 OAuth 边界 |
| `src/main/java/com/zood/cex/config/` | 启动配置、SQL migration runner |
| `web/` | UmiJS/React 前端 |
| `contracts/` | 测试 USDT 合约 |
| `scripts/` | 合约编译、部署、验证脚本 |
| `docs/` | 教学文档和 SVG 图解 |

## 核心能力

- Supabase GitHub 登录后端鉴权。
- 单交易对串行撮合器 `SymbolEngine`。
- HTTP 并发请求按 symbol 进入单交易对 actor 队列，`OrderBook` 不再依赖方法级锁。
- 撮合线程运行指标：队列积压、剩余容量、处理数、拒绝数、失败数、最近处理耗时、p50/p95/p99 延迟和健康状态。
- 撮合命令同步等待超时，超时后客户端用同一个 `clientOrderId` 安全重试。
- 跳表订单簿 `SkipListPriceLevelIndex`。
- 限价单、市价单、GTC、IOC、FOK、POST_ONLY。
- 价格优先、时间优先撮合。
- `clientOrderId` 下单幂等，避免浏览器/网关重试造成重复挂单。
- 部分成交、完全成交、撤单、改单。
- WAL 记录下单/撤单/改单/外部市商事件，支持重启恢复。
- PostgreSQL 订单、成交、订单事件、Outbox 表。
- RabbitMQ topic exchange 和 publisher confirm。
- Mock 市商流动性补足。
- Sepolia / Base Sepolia EVM 钱包和 ETH/ERC20 充值扫描。
- Solana Devnet Ed25519 托管钱包和 SOL 充值扫描。
- Tron Nile secp256k1/Base58Check 托管钱包和 TRX 充值扫描。
- WuKongIM 行情推送配置。

## 现货撮合教学文档

这一节是项目最核心的教学内容。更细的跳表图文版见：[docs/matching-skip-list.md](docs/matching-skip-list.md)。

### 1. 订单簿解决什么问题

交易所有两个方向的订单簿：

- 买盘 `bids`：用户愿意买入的价格，价格越高越优先。
- 卖盘 `asks`：用户愿意卖出的价格，价格越低越优先。

撮合时永远从对手盘最优价开始：

- 新买单进来，看卖盘最低价。
- 新卖单进来，看买盘最高价。

因此订单簿需要高效支持：

- 快速拿到最优价格档。
- 快速插入新价格档。
- 快速删除空价格档。
- 顺序遍历若干档生成盘口深度。

![订单簿结构](docs/assets/order-book-structure.svg)

### 2. 本项目的数据结构

```text
OrderBook
  bids: PriceLevelIndex
  asks: PriceLevelIndex

PriceLevelIndex
  price -> PriceLevel

PriceLevel
  FIFO queue<Order>
```

第一层 `PriceLevelIndex` 管价格档，默认实现是项目内置跳表。

第二层 `PriceLevel` 管同一个价格下的订单队列，同价位严格 FIFO，保证“价格优先、时间优先”。

核心代码：

```text
src/main/java/com/zood/cex/matching/domain/OrderBook.java
src/main/java/com/zood/cex/matching/domain/SkipListPriceLevelIndex.java
src/main/java/com/zood/cex/matching/domain/PriceLevel.java
src/main/java/com/zood/cex/matching/service/TradingPairMatchingService.java
```

### 3. 为什么用跳表

跳表可以理解成“带快速通道的有序链表”。最底层是一条完整有序链表，上层是随机抽样出来的快速索引。

![跳表查找路径](docs/assets/skip-list-search.svg)

平均复杂度：

```text
查找价格档: O(log n)
插入价格档: O(log n)
删除价格档: O(log n)
拿最优价:   O(1)
遍历深度:   O(depth)
```

这里的 `n` 是价格档数量，不是订单总数量。真实盘口里同一个价格可能挂很多订单，所以要把“价格档”和“订单队列”拆开。

### 4. 买盘和卖盘如何排序

同一个跳表实现通过不同 comparator 支持两个方向：

```java
this.bids = createPriceIndex(indexType, Comparator.reverseOrder());
this.asks = createPriceIndex(indexType, Comparator.naturalOrder());
```

含义：

- `bids` 使用倒序，最高买价在 `firstEntry()`。
- `asks` 使用正序，最低卖价在 `firstEntry()`。

撮合代码就可以统一取对手盘 `firstEntry()`，不需要分别写“找最高价”和“找最低价”两套逻辑。

### 5. 一笔订单如何撮合

![撮合流程](docs/assets/matching-flow.svg)

核心流程：

1. 校验订单交易对是否属于当前订单簿。
2. 创建 taker 订单，分配递增 `orderId` 和 `sequence`。
3. 处理特殊时效：
   - `POST_ONLY`：如果会立即吃单，直接拒绝。
   - `FOK`：如果不能全量成交，直接拒绝。
4. 从对手盘跳表拿最优价格档。
5. 判断是否 crossed：
   - 买单价格 `>=` 卖一价，可以成交。
   - 卖单价格 `<=` 买一价，可以成交。
   - 市价单总是可以吃已有流动性。
6. 在当前价格档内按 FIFO 队列逐笔成交。
7. maker 完全成交则从价格档队列移除。
8. 价格档空了则从跳表删除该价位。
9. taker 仍有剩余时：
   - `GTC` 限价单入簿，成为挂单。
   - `IOC` 或市价单剩余部分取消。
   - 允许外部流动性时，剩余数量路由到市商模块。

### 6. 挂单失败时怎么处理

挂单失败不应该写成一个“半成功订单”。本项目按失败阶段处理：

| 场景 | 处理方式 |
| :--- | :--- |
| 参数非法 | 直接拒绝，不进入订单簿 |
| 余额不足 | 资产冻结失败，订单不进入撮合 |
| `POST_ONLY` 会立即成交 | 拒绝，避免变成 taker |
| `FOK` 无法全量成交 | 拒绝，不产生部分成交 |
| `IOC` 部分成交后有剩余 | 成交部分写成交，剩余取消 |
| `GTC` 部分成交后有剩余 | 成交部分写成交，剩余进入订单簿 |
| 撮合服务异常 | WAL 未确认前不改变订单簿，下一轮重试或人工补偿 |

账务上要遵守：

```text
下单前冻结资产
成交后从 frozen 扣减，给对手方增加 available
取消或未成交剩余要解冻
成交流水不可变
订单状态可以流转，但不能抹掉历史事件
```

### 7. 单交易对部署模型

中大型交易所通常不会把所有热门交易对放在同一个撮合实例里。推荐模型：

```text
BTC-USDT -> 一个独立撮合器
ETH-USDT -> 一个独立撮合器
SOL-USDT -> 一个独立撮合器
```

每个进程内部只维护一个交易对的订单簿，避免不同交易对互相影响，也方便按交易对扩容、降级、迁移和故障隔离。

`SpotMatchingService` 是轻量多交易对路由层，适合教学、本地测试和管理后台。生产里的热门交易对更适合直接部署 `TradingPairMatchingService`。

当前项目已经把真实交易所常用的“单交易对单线程撮合”落进了主链路：

```text
HTTP 多线程请求
  -> SpotMatchingService
  -> SymbolEngine(ETH-USDT) / SymbolEngine(BTC-USDT) / ...
  -> TradingPairMatchingService
  -> OrderBook
```

也就是说，订单簿不再靠 `synchronized` 做粗粒度保护，而是靠 symbol engine 的队列保证同一个交易对内顺序执行。不同交易对可以并行，单个交易对内部保持确定顺序。

同一个 `symbol:userId:clientOrderId` 重复提交时，撮合器会返回原订单，不会再次入簿。这是交易 API 很重要的幂等语义：客户端超时后可以安全重试同一笔请求，而不是意外挂出两笔同价同量订单。

可以通过接口观察每个撮合分片：

```bash
curl http://localhost:12306/api/matching/engines
```

重点字段：

```text
queueSize                 当前排队命令数
queueCapacity             队列总容量
remainingQueueCapacity    队列剩余容量
queueUtilizationBps       队列使用率，单位 bps，10000 = 100%
maxObservedQueueSize      启动以来观察到的最大队列水位
submittedTasks            已入队任务数
processedTasks            已处理任务数
rejectedTasks             队列满、symbol 错误、engine 停止等拒绝数
failedTasks               执行异常数
lastTaskDurationMicros    最近一次任务耗时
averageTaskDurationMicros 平均任务耗时
maxTaskDurationMicros     最大任务耗时
p50TaskDurationMicros     最近窗口 p50 耗时
p95TaskDurationMicros     最近窗口 p95 耗时
p99TaskDurationMicros     最近窗口 p99 耗时
healthStatus              OK / BUSY / DEGRADED / STOPPED
healthReasons             非 OK 状态原因
lastProcessedAt           最近一次处理时间
```

`MATCHING_COMMAND_TIMEOUT_MS` 控制 API 等待撮合结果的最长时间。超时不代表命令一定失败，可能只是队列正在处理或撮合线程短暂变慢，所以真实客户端应该用相同 `clientOrderId` 重试，依赖幂等语义收敛到同一笔订单。

### 8. WAL、Outbox 和 RabbitMQ

教学版链路：

```text
下单 / 撤单 / 改单
  -> SymbolEngine 单线程排队
  -> WAL 落盘
  -> 内存跳表订单簿撮合
  -> 生成订单事件 / 成交事件
  -> PostgreSQL orders / trades / order_events / outbox_events
  -> Outbox Worker 投递 RabbitMQ
```

RabbitMQ 使用 topic exchange，建议 routing key：

```text
order.created.ETH-USDT
order.filled.ETH-USDT
order.canceled.ETH-USDT
trade.created.ETH-USDT
matching.external.fill
matching.external.reject
matching.external.timeout
market.depth.ETH-USDT
```

恢复时只重建订单簿，不重新发布历史撮合事件。成交事件由正常撮合路径发布，避免重启后重复通知下游。

### 9. 课堂练习

可以让同学做这些练习：

1. 把跳表层高概率从 `0.5` 改成 `0.25`，观察层数变化。
2. 写一个测试：连续插入 100 个买价，确认快照仍然从高到低。
3. 写一个测试：同价位 3 个订单，确认成交顺序是先进先出。
4. 对比 `SKIP_LIST` 和 `RED_BLACK_TREE` 在大量价格档下的快照耗时。
5. 模拟 `IOC` 部分成交，检查剩余数量不会入簿。
6. 模拟撮合失败，检查冻结资产是否被解冻。

## 三链热钱包充值

相关文档：[docs/3链热钱包充值完善.md](docs/3链热钱包充值完善.md)。

当前 native asset 主流程：

| 网络 | 钱包生成 | 扫链监听 | 入账 |
| :--- | :--- | :--- | :--- |
| Sepolia / Base Sepolia | EVM secp256k1 | ETH/ERC20 logs | `chain_deposits` 幂等入账 |
| Solana Devnet | Ed25519 | `getSignaturesForAddress` + `getTransaction` | SOL 入账 |
| Tron Nile | secp256k1 + Base58Check | TronGrid account transactions | TRX 入账 |

私钥会通过 AES-256-GCM 加密写入：

```text
hot_wallet_addresses.encrypted_private_key
hot_wallet_addresses.encryption_iv
hot_wallet_addresses.encryption_key_version
```

前端永远不应该读取私钥字段。

## 常用接口

| 方法 | 路径 | 说明 |
| :--- | :--- | :--- |
| `GET` | `/api/health` | 健康检查 |
| `GET` | `/api/market/snapshot?symbol=ETH-USDT&depth=10` | 盘口快照 |
| `GET` | `/api/market/trades?symbol=ETH-USDT` | 最近成交 |
| `GET` | `/api/market/push-config` | WuKongIM 行情推送配置 |
| `GET` | `/api/matching/engines` | 单交易对撮合线程运行状态 |
| `POST` | `/api/orders` | 提交限价单或市价单 |
| `POST` | `/api/orders/{orderId}/cancel` | 撤单 |
| `GET` | `/api/auth/config` | 浏览器登录所需的 Supabase URL 与 publishable key（不含 secret/service_role） |
| `POST` | `/api/assets/wallets/bootstrap` | 登录后幂等创建 EVM、Solana、Tron 三链托管钱包 |
| `GET` | `/api/assets/wallets` | 当前登录用户资产和三链充值地址 |
| `GET` | `/api/assets/deposits` | 当前登录用户充值记录 |
| `POST` | `/api/assets/deposits/simulate` | 教学模拟充值 |

`/api/assets/*` 需要 Supabase 登录态，前端通过 GitHub OAuth 登录后携带 Bearer token。

## 测试

```bash
mvn test
```

重点测试：

```bash
mvn -Dtest=OrderBookTest test
mvn -Dtest=SkipListPriceLevelIndexTest test
mvn -Dtest=SolanaChainDepositScannerTest test
mvn -Dtest=TronChainDepositScannerTest test
```

合约脚本：

```bash
npm install
npm run contracts:compile
npm run deploy:usdt:base-sepolia
npm run verify:usdt:base-sepolia
```

前端构建：

```bash
cd web
npm run build
```

## 参与贡献

请优先保持教学项目的可读性。核心规则：

- 现货撮合改动必须补单元测试。
- 订单簿状态只能通过撮合命令改变，不要绕过 `OrderBook` 直接改队列。
- 成交流水应保持不可变。
- 涉及余额变化时，要同时考虑 `available`、`frozen` 和幂等。
- 涉及 Supabase 表结构、RLS 或私钥字段时，必须检查 `src/main/resources/db/migration/`。
- 链上充值扫描失败不能推进 cursor，避免漏扫。
- 不要把生产私钥、Supabase service role、RPC key 写进 README 或前端代码。

## 更多文档

- [钱包微服务设计](docs/钱包微服务设计.md)
- [现货撮合面试手册](docs/现货撮合面试手册.md)
- [跳表订单簿撮合教学说明](docs/matching-skip-list.md)
- [三链热钱包充值完善方案](docs/3链热钱包充值完善.md)
