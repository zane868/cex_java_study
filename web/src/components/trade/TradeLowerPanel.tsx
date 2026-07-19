import { useCallback, useEffect, useMemo, useState } from 'react';
import { Bot, RefreshCw } from 'lucide-react';
import { signInWithSupabase } from '@/services/auth';
import {
  cancelOrderByClientId,
  fetchTradingActivity,
  type DemoMarketMakerStatus,
  type TradingActivity,
} from '@/services/market';

type LowerTab = 'positions' | 'orders' | 'history' | 'positions-history' | 'trades' | 'funds' | 'bots';

type TradeLowerPanelProps = {
  loggedIn: boolean;
  marketMakerStatuses: DemoMarketMakerStatus[];
  symbol: string;
};

const EMPTY_ACTIVITY: TradingActivity = {
  positions: [],
  orders: [],
  trades: [],
  fundFlows: [],
};

function numberLabel(value: string, digits = 8) {
  const number = Number(value);
  return Number.isFinite(number)
    ? number.toLocaleString(undefined, { maximumFractionDigits: digits })
    : '--';
}

function timeLabel(value: string | null) {
  if (!value) return '--';
  return new Date(value).toLocaleString('zh-CN', {
    hour12: false,
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  });
}

function shortReference(value: string) {
  return value.length > 18 ? `${value.slice(0, 8)}…${value.slice(-6)}` : value;
}

function EmptyState({ children }: { children: React.ReactNode }) {
  return <div className="bmtrade-lower-empty"><span>{children}</span></div>;
}

export function TradeLowerPanel({ loggedIn, marketMakerStatuses, symbol }: TradeLowerPanelProps) {
  const [activeTab, setActiveTab] = useState<LowerTab>('positions');
  const [activity, setActivity] = useState<TradingActivity>(EMPTY_ACTIVITY);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [canceling, setCanceling] = useState('');

  const refresh = useCallback(async (silent = false) => {
    if (!loggedIn) {
      setActivity(EMPTY_ACTIVITY);
      return;
    }
    if (!silent) setLoading(true);
    try {
      setActivity(await fetchTradingActivity(undefined, 100));
      setError('');
    } catch (requestError) {
      if (!silent) {
        setError(requestError instanceof Error ? requestError.message : '账户数据加载失败');
      }
    } finally {
      if (!silent) setLoading(false);
    }
  }, [loggedIn]);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  useEffect(() => {
    if (!loggedIn) return undefined;
    const timer = window.setInterval(() => {
      if (document.visibilityState === 'visible') void refresh(true);
    }, 10000);
    return () => window.clearInterval(timer);
  }, [loggedIn, refresh]);

  const openOrders = useMemo(
    () => activity.orders.filter((order) => order.status === 'OPEN' && Number(order.remainingAmount) > 0),
    [activity.orders],
  );
  const historyOrders = useMemo(
    () => activity.orders.filter((order) => order.status !== 'OPEN' || Number(order.remainingAmount) === 0),
    [activity.orders],
  );
  const positionCount = activity.positions.filter((position) => Number(position.available) + Number(position.frozen) > 0).length;
  const tabs: Array<[LowerTab, string]> = [
    ['positions', `当前持仓(${positionCount})`],
    ['orders', `当前委托(${openOrders.length})`],
    ['history', '历史委托'],
    ['positions-history', '历史仓位'],
    ['trades', '成交记录'],
    ['funds', '资金流水'],
    ['bots', '机器人'],
  ];

  const cancelOrder = async (clientOrderId: string) => {
    setCanceling(clientOrderId);
    try {
      await cancelOrderByClientId(clientOrderId);
      await refresh(true);
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : '撤单失败');
    } finally {
      setCanceling('');
    }
  };

  const renderContent = () => {
    if (activeTab !== 'bots' && !loggedIn) {
      return (
        <div className="bmtrade-lower-empty">
          <span>登录后查看账户持仓、委托与成交记录</span>
          <button onClick={signInWithSupabase}>登录</button>
        </div>
      );
    }
    if (loading && activeTab !== 'bots') return <EmptyState>正在同步账户数据…</EmptyState>;
    if (error && activeTab !== 'bots') {
      return <div className="bmtrade-lower-empty"><span>{error}</span><button onClick={() => void refresh()}>重试</button></div>;
    }

    if (activeTab === 'positions') {
      if (activity.positions.length === 0) return <EmptyState>暂无现货持仓</EmptyState>;
      return (
        <div className="bmtrade-data-table columns-6">
          <div className="head"><span>资产</span><span>网络</span><span>可用</span><span>冻结</span><span>总额</span><span>更新时间</span></div>
          {activity.positions.map((position) => (
            <div key={`${position.asset}-${position.chain}-${position.network}`}>
              <strong>{position.asset}</strong><span>{position.network}</span><span>{numberLabel(position.available)}</span><span>{numberLabel(position.frozen)}</span><span>{numberLabel(String(Number(position.available) + Number(position.frozen)))}</span><span>{timeLabel(position.updatedAt)}</span>
            </div>
          ))}
        </div>
      );
    }

    if (activeTab === 'orders') {
      if (openOrders.length === 0) return <EmptyState>暂无当前委托</EmptyState>;
      return (
        <div className="bmtrade-data-table columns-7">
          <div className="head"><span>下单时间</span><span>交易对</span><span>方向</span><span>状态</span><span>已成交</span><span>剩余冻结</span><span>操作</span></div>
          {openOrders.map((order) => (
            <div key={order.clientOrderId}>
              <span>{timeLabel(order.createdAt)}</span><strong>{order.symbol.replace('-', '/')}</strong><span className={order.side === 'BUY' ? 'up' : 'down'}>{order.side === 'BUY' ? '买入' : '卖出'}</span><span>委托中</span><span>{numberLabel(order.filledQuantity)}</span><span>{numberLabel(order.remainingAmount)} {order.lockedAsset}</span><span><button className="bmtrade-table-action" disabled={canceling === order.clientOrderId} onClick={() => void cancelOrder(order.clientOrderId)}>{canceling === order.clientOrderId ? '撤单中' : '撤单'}</button></span>
            </div>
          ))}
        </div>
      );
    }

    if (activeTab === 'history') {
      if (historyOrders.length === 0) return <EmptyState>暂无历史委托</EmptyState>;
      return (
        <div className="bmtrade-data-table columns-7">
          <div className="head"><span>下单时间</span><span>交易对</span><span>方向</span><span>状态</span><span>已成交量</span><span>成交金额</span><span>委托号</span></div>
          {historyOrders.map((order) => (
            <div key={order.clientOrderId}>
              <span>{timeLabel(order.createdAt)}</span><strong>{order.symbol.replace('-', '/')}</strong><span className={order.side === 'BUY' ? 'up' : 'down'}>{order.side === 'BUY' ? '买入' : '卖出'}</span><span>{order.status === 'FILLED' ? '全部成交' : '已撤销'}</span><span>{numberLabel(order.filledQuantity)}</span><span>{numberLabel(order.filledQuote)} USDT</span><span title={order.clientOrderId}>{shortReference(order.clientOrderId)}</span>
            </div>
          ))}
        </div>
      );
    }

    if (activeTab === 'positions-history') {
      return <EmptyState>当前为现货交易，不产生开仓/平仓历史；请在“成交记录”查看买卖明细</EmptyState>;
    }

    if (activeTab === 'trades') {
      if (activity.trades.length === 0) return <EmptyState>暂无用户成交记录</EmptyState>;
      return (
        <div className="bmtrade-data-table columns-7">
          <div className="head"><span>成交时间</span><span>交易对</span><span>方向</span><span>角色</span><span>成交价格</span><span>成交数量</span><span>成交金额</span></div>
          {activity.trades.map((trade) => (
            <div key={trade.settlementKey}>
              <span>{timeLabel(trade.createdAt)}</span><strong>{trade.symbol.replace('-', '/')}</strong><span className={trade.side === 'BUY' ? 'up' : 'down'}>{trade.side === 'BUY' ? '买入' : '卖出'}</span><span>{trade.liquidityRole === 'MAKER' ? '挂单方' : '吃单方'}</span><span>{numberLabel(trade.price)}</span><span>{numberLabel(trade.quantity)}</span><span>{numberLabel(String(Math.abs(Number(trade.quoteDelta))))} USDT</span>
            </div>
          ))}
        </div>
      );
    }

    if (activeTab === 'funds') {
      if (activity.fundFlows.length === 0) return <EmptyState>暂无资金流水</EmptyState>;
      return (
        <div className="bmtrade-data-table columns-6">
          <div className="head"><span>时间</span><span>类型</span><span>资产</span><span>变动额</span><span>状态</span><span>关联单号</span></div>
          {activity.fundFlows.map((flow, index) => {
            const amount = Number(flow.amount);
            const type = flow.type === 'DEPOSIT' ? '充值' : flow.type === 'TRADE_BASE' ? '现货成交' : '交易结算';
            return (
              <div key={`${flow.reference}-${flow.type}-${index}`}>
                <span>{timeLabel(flow.createdAt)}</span><span>{type}</span><strong>{flow.asset}</strong><span className={amount >= 0 ? 'up' : 'down'}>{amount > 0 ? '+' : ''}{numberLabel(flow.amount)}</span><span>{flow.status === 'CREDITED' || flow.status === 'SETTLED' ? '已完成' : flow.status}</span><span title={flow.reference}>{shortReference(flow.reference)}</span>
              </div>
            );
          })}
        </div>
      );
    }

    const orderedBots = [...marketMakerStatuses].sort((left, right) => Number(right.symbol === symbol) - Number(left.symbol === symbol));
    if (orderedBots.length === 0) return <EmptyState>机器人状态同步中…</EmptyState>;
    return (
      <div className="bmtrade-data-table columns-7 bots">
        <div className="head"><span>交易对</span><span>运行状态</span><span>行情源</span><span>参考价</span><span>深度档位</span><span>挂单数</span><span>最后刷新</span></div>
        {orderedBots.map((bot) => (
          <div key={bot.symbol} className={bot.symbol === symbol ? 'selected' : undefined}>
            <strong><Bot size={11} /> {bot.symbol.replace('-', '/')}</strong><span className={bot.running ? 'up' : 'down'}>{bot.running ? '运行中' : '已停止'}</span><span>{bot.source === 'OKX_PUBLIC_TICKER' ? 'OKX 公共行情' : '配置基准价'}</span><span>{numberLabel(bot.referencePrice ?? '0')}</span><span>{bot.depthLevels}</span><span>{bot.restingOrders}</span><span>{timeLabel(bot.lastRefreshAt)}</span>
          </div>
        ))}
      </div>
    );
  };

  return (
    <section className="bmtrade-panel bmtrade-lower-panel">
      <div className="bmtrade-lower-tabs" role="tablist" aria-label="账户交易记录">
        {tabs.map(([id, label]) => (
          <button key={id} role="tab" aria-selected={activeTab === id} className={activeTab === id ? 'active' : undefined} onClick={() => setActiveTab(id)}>{label}</button>
        ))}
        <button className="refresh" onClick={() => void refresh()} disabled={!loggedIn || loading} title="刷新账户数据"><RefreshCw size={12} /></button>
      </div>
      <div className="bmtrade-lower-content">{renderContent()}</div>
    </section>
  );
}
