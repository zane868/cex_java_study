# USDT 本位永续合约服务

该服务用于测试环境模拟交易。账户、订单、持仓和账本与现货隔离，行情只读取 OKX 公共永续合约 ticker，不连接交易所账户。

## 合约与行情

- `GET /api/perpetual/contracts`：支持的合约、精度、杠杆、费率及标记价。
- `GET /api/perpetual/ticker?symbol=BTC-USDT-SWAP`：单合约标记价、最优买卖价。

以上两个接口可匿名读取。行情不可用时禁止新成交，避免使用失真的价格。

## 账户接口

以下接口要求 Supabase Bearer JWT：

- `GET /api/perpetual/account`：余额、可用保证金、委托冻结、逐仓保证金、未实现盈亏、权益和持仓。
- `GET /api/perpetual/orders?state=ALL&limit=100`：订单列表，`state` 支持 `ALL`、`OPEN`、`HISTORY`。
- `GET /api/perpetual/fills?limit=100`：成交记录。
- `GET /api/perpetual/ledger?limit=100`：模拟金、手续费、平仓结算、资金费和强平流水。
- `POST /api/perpetual/orders/{orderId}/cancel`：撤销属于当前用户的未成交订单。

测试环境首次读取合约账户时会创建独立账户，并按 `PERPETUAL_INITIAL_DEMO_BALANCE` 发放模拟 USDT。生产环境必须把该值设为 `0`，再接入正式划转流程。

## 下单

`POST /api/perpetual/orders`

```json
{
  "clientOrderId": "optional-idempotency-key",
  "symbol": "BTC-USDT-SWAP",
  "side": "BUY",
  "positionAction": "OPEN",
  "type": "LIMIT",
  "timeInForce": "GTC",
  "price": 64000,
  "quantity": 0.001,
  "leverage": 10
}
```

方向映射：

| 操作 | BUY | SELL |
|---|---|---|
| `OPEN` | 开多 | 开空 |
| `CLOSE` | 平空 | 平多 |

市价单必须省略 `price`，并按 `IOC` 执行。限价单支持 `GTC` 和 `IOC`。同一用户的 `clientOrderId` 唯一，重复请求返回原订单。

## 风控与结算

- 初始保证金：`成交名义价值 / 杠杆`。
- 未实现盈亏：多仓为 `(标记价 - 开仓均价) × 数量`，空仓相反。
- 逐仓强平：`逐仓保证金 + 未实现盈亏 <= 标记名义价值 × 维持保证金率`。
- 正资金费率下多仓支付、空仓收取；按固定窗口幂等结算到逐仓保证金。
- 生命周期任务每 2 秒检查一次可成交限价委托、资金费和强平条件。
- 订单、余额、持仓、成交和账本在同一个 PostgreSQL 事务内更新，并使用行锁避免重复结算。
