import {
  ClipboardList,
  History,
  ListChecks,
  RefreshCw,
  SearchX,
  ShieldCheck,
  SlidersHorizontal,
} from 'lucide-react';
import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'umi';
import { GateShell } from '@/components/GateShell';
import { LoadingSkeleton } from '@/components/LoadingSkeleton';
import { useGateAuth } from '@/hooks/useGateAuth';
import { signInWithSupabase } from '@/services/auth';
import {
  cancelUserOrder,
  fetchUserOrders,
  tradeMarkets,
  type UserOrder,
} from '@/services/market';

type OrderView = 'open' | 'history' | 'fills';
type SideFilter = 'ALL' | 'BUY' | 'SELL';
type TypeFilter = 'ALL' | 'LIMIT' | 'MARKET';

const OPEN_STATUSES = new Set([
  'NEW',
  'PARTIALLY_FILLED',
  'PARTIALLY_FILLED_INTERNAL',
  'PARTIALLY_FILLED_EXTERNAL',
  'ROUTING_EXTERNAL',
]);

const STATUS_LABELS: Record<string, string> = {
  CANCELED: '已撤销',
  EXTERNAL_REJECTED: '外部流动性拒绝',
  EXTERNAL_TIMEOUT: '外部流动性超时',
  FAILED: '失败',
  FILLED: '全部成交',
  NEW: '委托中',
  PARTIALLY_FILLED: '部分成交',
  PARTIALLY_FILLED_EXTERNAL: '部分成交',
  PARTIALLY_FILLED_INTERNAL: '部分成交',
  REJECTED: '已拒绝',
  ROUTING_EXTERNAL: '撮合中',
};

function marketFor(symbol: string) {
  return tradeMarkets.find((market) => market.symbol === symbol);
}

function formatDecimal(value: string | null, digits = 8) {
  if (value == null) return '市价';
  const parsed = Number(value);
  return Number.isFinite(parsed)
    ? parsed.toLocaleString(undefined, { maximumFractionDigits: digits })
    : value;
}

function formatOrderTime(value: string) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '--';
  return date.toLocaleString('zh-CN', {
    day: '2-digit',
    hour: '2-digit',
    hour12: false,
    minute: '2-digit',
    month: '2-digit',
    second: '2-digit',
  });
}

function orderTotal(order: UserOrder) {
  if (!order.price) return '--';
  const total = Number(order.price) * Number(order.quantity);
  return Number.isFinite(total) ? total.toLocaleString(undefined, { maximumFractionDigits: 2 }) : '--';
}

export default function OrdersPage() {
  const { loggedIn } = useGateAuth();
  const [view, setView] = useState<OrderView>('open');
  const [orders, setOrders] = useState<UserOrder[]>([]);
  const [sideFilter, setSideFilter] = useState<SideFilter>('ALL');
  const [typeFilter, setTypeFilter] = useState<TypeFilter>('ALL');
  const [symbolFilter, setSymbolFilter] = useState('ALL');
  const [loading, setLoading] = useState(false);
  const [initialLoadComplete, setInitialLoadComplete] = useState(false);
  const [refreshing, setRefreshing] = useState(false);
  const [cancelingKey, setCancelingKey] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const loadOrders = useCallback(async (initial = false) => {
    initial ? setLoading(true) : setRefreshing(true);
    try {
      const result = await fetchUserOrders({ state: 'ALL', limit: 200 });
      setOrders(result);
      setError(null);
    } catch (loadError) {
      setError(loadError instanceof Error ? loadError.message : '订单数据加载失败');
    } finally {
      if (initial) setInitialLoadComplete(true);
      setLoading(false);
      setRefreshing(false);
    }
  }, []);

  useEffect(() => {
    if (!loggedIn) {
      setOrders([]);
      setLoading(false);
      setInitialLoadComplete(false);
      return undefined;
    }
    setInitialLoadComplete(false);
    void loadOrders(true);
    const timer = window.setInterval(() => void loadOrders(false), 5000);
    return () => window.clearInterval(timer);
  }, [loadOrders, loggedIn]);

  const counts = useMemo(() => ({
    fills: orders.filter((order) => Number(order.filledQuantity) > 0).length,
    history: orders.filter((order) => !OPEN_STATUSES.has(order.status)).length,
    open: orders.filter((order) => OPEN_STATUSES.has(order.status)).length,
  }), [orders]);

  const displayedOrders = useMemo(() => {
    const scoped = orders.filter((order) => {
      if (view === 'open') return OPEN_STATUSES.has(order.status);
      if (view === 'history') return !OPEN_STATUSES.has(order.status);
      return Number(order.filledQuantity) > 0;
    });
    return scoped.filter((order) => (
      (symbolFilter === 'ALL' || order.symbol === symbolFilter)
      && (sideFilter === 'ALL' || order.side === sideFilter)
      && (typeFilter === 'ALL' || order.type === typeFilter)
    ));
  }, [orders, sideFilter, symbolFilter, typeFilter, view]);

  const handleCancel = async (order: UserOrder) => {
    const key = `${order.symbol}-${order.orderId}`;
    if (cancelingKey) return;
    setCancelingKey(key);
    try {
      const canceled = await cancelUserOrder(order.symbol, order.orderId);
      setOrders((current) => current.map((item) => (
        item.orderId === canceled.orderId && item.symbol === canceled.symbol ? canceled : item
      )));
      setError(null);
    } catch (cancelError) {
      setError(cancelError instanceof Error ? cancelError.message : '撤单失败，请稍后重试');
    } finally {
      setCancelingKey(null);
    }
  };

  const resetFilters = () => {
    setSideFilter('ALL');
    setTypeFilter('ALL');
    setSymbolFilter('ALL');
  };

  const activeFilters = sideFilter !== 'ALL' || typeFilter !== 'ALL' || symbolFilter !== 'ALL';
  const title = view === 'open' ? '当前委托' : view === 'history' ? '历史委托' : '成交记录';

  return (
    <GateShell activeNav="orders">
      <div className="orders-workspace">
        <aside className="orders-sidebar" aria-label="订单类型">
          <div className="orders-sidebar-head">
            <span><ClipboardList size={17} /> 现货订单</span>
            <ShieldCheck size={15} aria-label="账户数据已隔离" />
          </div>
          <nav role="tablist" aria-label="现货订单视图">
            <button role="tab" aria-selected={view === 'open'} className={view === 'open' ? 'active' : undefined} onClick={() => setView('open')}>
              <span><ListChecks size={16} /> 当前委托</span><b>{counts.open}</b>
            </button>
            <button role="tab" aria-selected={view === 'history'} className={view === 'history' ? 'active' : undefined} onClick={() => setView('history')}>
              <span><History size={16} /> 历史委托</span><b>{counts.history}</b>
            </button>
            <button role="tab" aria-selected={view === 'fills'} className={view === 'fills' ? 'active' : undefined} onClick={() => setView('fills')}>
              <span><ClipboardList size={16} /> 成交记录</span><b>{counts.fills}</b>
            </button>
          </nav>
          <div className="orders-sidebar-note">
            <ShieldCheck size={15} />
            <div><strong>模拟现货账户</strong><span>仅展示当前 GitHub 账户的教学订单</span></div>
          </div>
        </aside>

        <section className="orders-main" aria-labelledby="orders-page-title">
          <header className="orders-main-head">
            <div>
              <span>现货订单 / {title}</span>
              <h1 id="orders-page-title">{title}</h1>
            </div>
            <div className="orders-head-actions">
              <button className="orders-refresh" disabled={!loggedIn || refreshing} onClick={() => void loadOrders(false)}>
                <RefreshCw size={15} className={refreshing ? 'spinning' : undefined} /> 刷新
              </button>
              <Link className="orders-trade-link" to="/trade">去交易</Link>
            </div>
          </header>

          <section className="orders-filter-bar" aria-label="订单筛选">
            <div className="orders-filter-title"><SlidersHorizontal size={15} /> 筛选</div>
            <label>类型
              <select value={typeFilter} onChange={(event) => setTypeFilter(event.target.value as TypeFilter)}>
                <option value="ALL">全部类型</option><option value="LIMIT">限价单</option><option value="MARKET">市价单</option>
              </select>
            </label>
            <label>方向
              <select value={sideFilter} onChange={(event) => setSideFilter(event.target.value as SideFilter)}>
                <option value="ALL">全部方向</option><option value="BUY">买入</option><option value="SELL">卖出</option>
              </select>
            </label>
            <label>交易对
              <select value={symbolFilter} onChange={(event) => setSymbolFilter(event.target.value)}>
                <option value="ALL">全部交易对</option>
                {tradeMarkets.map((market) => <option key={market.symbol} value={market.symbol}>{market.base}/{market.quote}</option>)}
              </select>
            </label>
            <button className="orders-reset" disabled={!activeFilters} onClick={resetFilters}>重置</button>
          </section>

          {error && <div className="orders-error" role="alert">{error}<button onClick={() => setError(null)} aria-label="关闭错误提示">×</button></div>}

          {!loggedIn ? (
            <section className="orders-login-state">
              <ShieldCheck size={34} />
              <strong>登录后查看你的现货订单</strong>
              <span>订单数据按账户隔离，登录后可查看委托、成交并撤销未成交订单。</span>
              <button onClick={() => void signInWithSupabase().catch((loginError) => setError(loginError instanceof Error ? loginError.message : '登录失败'))}>GitHub 授权登录</button>
            </section>
          ) : (
            <section className="orders-table-panel" aria-busy={loading || !initialLoadComplete}>
              <div className="orders-table-summary">
                <span>共 <b>{displayedOrders.length}</b> 条记录</span>
                <em>每 5 秒自动同步 · 时间为本地时区</em>
              </div>
              {loading || !initialLoadComplete ? (
                <div className="orders-loading" aria-label="正在加载订单" role="status">
                  {[1, 2, 3, 4, 5].map((item) => (
                    <div className="orders-table-row skeleton" key={item}>
                      {[1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11].map((column) => (
                        <LoadingSkeleton className={column === 1 ? 'text wide' : column === 2 ? 'text medium' : 'text short'} key={column} />
                      ))}
                    </div>
                  ))}
                </div>
              ) : displayedOrders.length === 0 ? (
                <div className="orders-empty">
                  <SearchX size={40} />
                  <strong>{activeFilters ? '没有符合筛选条件的订单' : `暂无${title}`}</strong>
                  <span>{activeFilters ? '可以重置筛选条件后再查看' : view === 'open' ? '提交限价单后，未成交部分会显示在这里' : '完成交易后，记录会显示在这里'}</span>
                  {activeFilters ? <button onClick={resetFilters}>重置筛选</button> : <Link to="/trade">去交易</Link>}
                </div>
              ) : (
                <div className="orders-table-scroll">
                  <div className="orders-table" role="table" aria-label={`${title}列表`}>
                    <div className="orders-table-row head" role="row">
                      <span>下单时间</span><span>交易对</span><span>方向</span><span>类型</span><span>委托价</span><span>成交均价</span><span>委托量</span><span>成交量</span><span>委托金额</span><span>状态</span><span>操作</span>
                    </div>
                    {displayedOrders.map((order) => {
                      const market = marketFor(order.symbol);
                      const rowKey = `${order.symbol}-${order.orderId}`;
                      return (
                        <div className="orders-table-row" role="row" key={rowKey}>
                          <span className="orders-time">{formatOrderTime(order.createdAt)}<small>#{order.orderId}</small></span>
                          <span className="orders-pair">{market && <img src={market.logo} alt="" />}<b>{market?.base ?? order.symbol.split('-')[0]}</b><small>/{market?.quote ?? order.symbol.split('-')[1]}</small></span>
                          <span className={order.side === 'BUY' ? 'order-buy' : 'order-sell'}>{order.side === 'BUY' ? '买入' : '卖出'}</span>
                          <span>{order.type === 'LIMIT' ? '限价' : '市价'}</span>
                          <span>{formatDecimal(order.price, market?.priceDigits)}</span>
                          <span>{Number(order.filledQuantity) > 0 ? formatDecimal(order.price, market?.priceDigits) : '--'}</span>
                          <span>{formatDecimal(order.quantity, market?.quantityDigits)}</span>
                          <span>{formatDecimal(order.filledQuantity, market?.quantityDigits)}</span>
                          <span>{orderTotal(order)} <small>{market?.quote ?? 'USDT'}</small></span>
                          <span><i className={`order-status ${OPEN_STATUSES.has(order.status) ? 'open' : order.status === 'FILLED' ? 'filled' : 'closed'}`} />{STATUS_LABELS[order.status] ?? order.status}</span>
                          <span>{OPEN_STATUSES.has(order.status) ? (
                            <button className="orders-cancel" disabled={cancelingKey !== null} onClick={() => void handleCancel(order)}>
                              {cancelingKey === rowKey ? '撤销中' : '撤单'}
                            </button>
                          ) : '--'}</span>
                        </div>
                      );
                    })}
                  </div>
                </div>
              )}
            </section>
          )}
        </section>
      </div>
    </GateShell>
  );
}
