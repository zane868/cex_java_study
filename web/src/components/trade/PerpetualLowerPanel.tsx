import { RefreshCw } from 'lucide-react';
import { useMemo, useState, type ReactNode } from 'react';
import { signInWithSupabase } from '@/services/auth';
import {
  cancelPerpetualOrder,
  type PerpetualAccount,
  type PerpetualFill,
  type PerpetualLedgerEntry,
  type PerpetualOrder,
  type PerpetualPositionHistory,
} from '@/services/perpetual';

type PerpetualTab = 'positions' | 'orders' | 'history' | 'position-history' | 'fills' | 'ledger';

type PerpetualLowerPanelProps = {
  account: PerpetualAccount | null;
  error: string;
  fills: PerpetualFill[];
  ledger: PerpetualLedgerEntry[];
  loading: boolean;
  loggedIn: boolean;
  orders: PerpetualOrder[];
  positionHistory: PerpetualPositionHistory[];
  onRefresh: (silent?: boolean) => Promise<void>;
};

const EMPTY_LABELS: Record<PerpetualTab, string> = {
  positions: '暂无永续持仓',
  orders: '暂无当前合约委托',
  history: '暂无历史合约委托',
  'position-history': '暂无历史仓位',
  fills: '暂无合约成交记录',
  ledger: '暂无合约资金流水',
};

export function PerpetualLowerPanel({
  account,
  error,
  fills,
  ledger,
  loading,
  loggedIn,
  orders,
  positionHistory,
  onRefresh,
}: PerpetualLowerPanelProps) {
  const [activeTab, setActiveTab] = useState<PerpetualTab>('positions');
  const [canceling, setCanceling] = useState<number | null>(null);
  const openOrders = useMemo(() => orders.filter((order) => order.status === 'OPEN'), [orders]);
  const historyOrders = useMemo(() => orders.filter((order) => order.status !== 'OPEN'), [orders]);
  const tabs: Array<[PerpetualTab, string]> = [
    ['positions', `当前持仓(${account?.positions.length ?? 0})`],
    ['orders', `当前委托(${openOrders.length})`],
    ['history', '历史委托'],
    ['position-history', '历史仓位'],
    ['fills', '成交记录'],
    ['ledger', '资金流水'],
  ];

  const cancelOrder = async (orderId: number) => {
    setCanceling(orderId);
    try {
      await cancelPerpetualOrder(orderId);
      await onRefresh(true);
    } finally {
      setCanceling(null);
    }
  };

  const renderContent = () => {
    if (!loggedIn) {
      return <EmptyState action={<button onClick={signInWithSupabase}>登录</button>}>登录后查看永续持仓、委托与资金流水</EmptyState>;
    }
    if (loading) return <EmptyState>正在同步永续账户…</EmptyState>;
    if (error) return <EmptyState action={<button onClick={() => void onRefresh()}>重试</button>}>{error}</EmptyState>;

    if (activeTab === 'positions') {
      if (!account?.positions.length) return <EmptyState>{EMPTY_LABELS.positions}</EmptyState>;
      return (
        <div className="bmtrade-data-table columns-8 perpetual-table">
          <div className="head"><span>合约</span><span>方向/杠杆</span><span>持仓量</span><span>开仓均价</span><span>标记价格</span><span>强平价格</span><span>保证金</span><span>未实现盈亏</span></div>
          {account.positions.map((position) => (
            <div key={position.positionId}>
              <strong>{displaySymbol(position.symbol)}</strong>
              <span className={position.side === 'LONG' ? 'up' : 'down'}>{position.side === 'LONG' ? '多' : '空'} {numberLabel(position.leverage, 2)}x</span>
              <span>{numberLabel(position.quantity)}</span>
              <span>{numberLabel(position.averageEntryPrice)}</span>
              <span>{numberLabel(position.markPrice)}</span>
              <span>{numberLabel(position.liquidationPrice)}</span>
              <span>{numberLabel(position.isolatedMargin)} USDT</span>
              <span className={position.unrealizedPnl >= 0 ? 'up' : 'down'}>{signedNumber(position.unrealizedPnl)} USDT</span>
            </div>
          ))}
        </div>
      );
    }

    if (activeTab === 'orders') {
      if (!openOrders.length) return <EmptyState>{EMPTY_LABELS.orders}</EmptyState>;
      return (
        <div className="bmtrade-data-table columns-8 perpetual-table">
          <div className="head"><span>时间</span><span>合约</span><span>开/平</span><span>方向</span><span>类型</span><span>委托价</span><span>数量</span><span>操作</span></div>
          {openOrders.map((order) => (
            <div key={order.orderId}>
              <span>{timeLabel(order.createdAt)}</span><strong>{displaySymbol(order.symbol)}</strong><span>{order.positionAction === 'OPEN' ? '开仓' : '平仓'}</span><span className={order.positionSide === 'LONG' ? 'up' : 'down'}>{order.positionSide === 'LONG' ? '多' : '空'} {order.leverage}x</span><span>{order.type === 'MARKET' ? '市价' : '限价'}</span><span>{order.price == null ? '市价' : numberLabel(order.price)}</span><span>{numberLabel(order.quantity)}</span><span><button className="bmtrade-table-action" disabled={canceling === order.orderId} onClick={() => void cancelOrder(order.orderId)}>{canceling === order.orderId ? '撤单中' : '撤单'}</button></span>
            </div>
          ))}
        </div>
      );
    }

    if (activeTab === 'history') {
      if (!historyOrders.length) return <EmptyState>{EMPTY_LABELS.history}</EmptyState>;
      return (
        <div className="bmtrade-data-table columns-8 perpetual-table">
          <div className="head"><span>时间</span><span>合约</span><span>开/平</span><span>方向</span><span>状态</span><span>委托量</span><span>成交价</span><span>来源</span></div>
          {historyOrders.map((order) => (
            <div key={order.orderId}>
              <span>{timeLabel(order.createdAt)}</span><strong>{displaySymbol(order.symbol)}</strong><span>{order.positionAction === 'OPEN' ? '开仓' : '平仓'}</span><span className={order.positionSide === 'LONG' ? 'up' : 'down'}>{order.positionSide === 'LONG' ? '多' : '空'}</span><span>{orderStatus(order)}</span><span>{numberLabel(order.quantity)}</span><span>{order.averageFillPrice == null ? '--' : numberLabel(order.averageFillPrice)}</span><span>{order.source === 'LIQUIDATION' ? '强平系统' : '用户委托'}</span>
            </div>
          ))}
        </div>
      );
    }

    if (activeTab === 'position-history') {
      if (!positionHistory.length) return <EmptyState>{EMPTY_LABELS['position-history']}</EmptyState>;
      return (
        <div className="bmtrade-data-table columns-8 perpetual-table">
          <div className="head"><span>合约</span><span>方向/杠杆</span><span>累计数量</span><span>开仓均价</span><span>平仓均价</span><span>已实现盈亏</span><span>状态</span><span>平仓时间</span></div>
          {positionHistory.map((position) => (
            <div key={position.positionId}>
              <strong>{displaySymbol(position.symbol)}</strong><span className={position.side === 'LONG' ? 'up' : 'down'}>{position.side === 'LONG' ? '多' : '空'} {numberLabel(position.leverage, 2)}x</span><span>{numberLabel(position.closedQuantity)}</span><span>{numberLabel(position.averageEntryPrice)}</span><span>{position.averageExitPrice == null ? '--' : numberLabel(position.averageExitPrice)}</span><span className={position.realizedPnl >= 0 ? 'up' : 'down'}>{signedNumber(position.realizedPnl)} USDT</span><span>{position.status === 'LIQUIDATED' ? '已强平' : '已平仓'}</span><span>{timeLabel(position.closedAt)}</span>
            </div>
          ))}
        </div>
      );
    }

    if (activeTab === 'fills') {
      if (!fills.length) return <EmptyState>{EMPTY_LABELS.fills}</EmptyState>;
      return (
        <div className="bmtrade-data-table columns-7">
          <div className="head"><span>成交时间</span><span>合约</span><span>方向</span><span>成交价格</span><span>数量</span><span>手续费</span><span>已实现盈亏</span></div>
          {fills.map((fill) => (
            <div key={fill.fillId}><span>{timeLabel(fill.createdAt)}</span><strong>{displaySymbol(fill.symbol)}</strong><span className={fill.positionSide === 'LONG' ? 'up' : 'down'}>{fill.positionSide === 'LONG' ? '多' : '空'}</span><span>{numberLabel(fill.executionPrice)}</span><span>{numberLabel(fill.quantity)}</span><span>{numberLabel(fill.fee)} USDT</span><span className={fill.realizedPnl >= 0 ? 'up' : 'down'}>{signedNumber(fill.realizedPnl)} USDT</span></div>
          ))}
        </div>
      );
    }

    if (!ledger.length) return <EmptyState>{EMPTY_LABELS.ledger}</EmptyState>;
    return (
      <div className="bmtrade-data-table columns-6">
        <div className="head"><span>时间</span><span>类型</span><span>变动额</span><span>钱包余额</span><span>关联类型</span><span>关联编号</span></div>
        {ledger.map((entry) => (
          <div key={entry.entryId}><span>{timeLabel(entry.createdAt)}</span><span>{ledgerType(entry.entryType)}</span><span className={entry.amount >= 0 ? 'up' : 'down'}>{signedNumber(entry.amount)} USDT</span><span>{numberLabel(entry.walletBalanceAfter)} USDT</span><span>{entry.referenceType}</span><span title={entry.referenceId}>{shortReference(entry.referenceId)}</span></div>
        ))}
      </div>
    );
  };

  return (
    <section className="bmtrade-panel bmtrade-lower-panel">
      <div className="bmtrade-lower-tabs" role="tablist" aria-label="永续账户记录">
        {tabs.map(([id, label]) => <button key={id} role="tab" aria-selected={activeTab === id} className={activeTab === id ? 'active' : undefined} onClick={() => setActiveTab(id)}>{label}</button>)}
        <button className="refresh" aria-label="刷新永续账户" onClick={() => void onRefresh()} disabled={!loggedIn || loading}><RefreshCw size={12} /></button>
      </div>
      <div className="bmtrade-lower-content">{renderContent()}</div>
    </section>
  );
}

function EmptyState({ action, children }: { action?: ReactNode; children: ReactNode }) {
  return <div className="bmtrade-lower-empty"><span>{children}</span>{action}</div>;
}

function displaySymbol(symbol: string) {
  return symbol.replace('-USDT-SWAP', '/USDT');
}

function numberLabel(value: number, digits = 8) {
  return value.toLocaleString(undefined, { maximumFractionDigits: digits });
}

function signedNumber(value: number) {
  return `${value > 0 ? '+' : ''}${numberLabel(value)}`;
}

function timeLabel(value: string | null) {
  if (!value) return '--';
  return new Date(value).toLocaleString(undefined, { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit' });
}

function shortReference(value: string) {
  return value.length <= 18 ? value : `${value.slice(0, 8)}…${value.slice(-6)}`;
}

function orderStatus(order: PerpetualOrder) {
  if (order.source === 'LIQUIDATION') return '强平成交';
  if (order.status === 'FILLED') return '全部成交';
  if (order.status === 'CANCELED') return '已撤销';
  return '已拒绝';
}

function ledgerType(type: PerpetualLedgerEntry['entryType']) {
  return {
    DEMO_CREDIT: '模拟金',
    TRADING_FEE: '交易手续费',
    TRADE_SETTLEMENT: '平仓结算',
    FUNDING_FEE: '资金费',
    LIQUIDATION: '强平结算',
  }[type];
}
