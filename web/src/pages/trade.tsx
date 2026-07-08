import { useEffect, useMemo, useRef, useState } from 'react';
import { GateShell } from '@/components/GateShell';
import { useGateAuth } from '@/hooks/useGateAuth';
import {
  ACTIVE_SYMBOL,
  computeMarketStats,
  fetchMarketSnapshot,
  fetchRecentTrades,
  formatPrice,
  snapshotToRows,
  submitOrder,
  tradesToRows,
  type BookRow,
  type MarketStats,
  type RecentTrade,
} from '@/services/market';
import { accessToken, signInWithSupabase } from '@/services/auth';
import { connectWukongIm, fetchWukongImConfig } from '@/services/wukongim';

const MARKET_POLL_MS = 3000;
const TIMEFRAMES = ['1m', '5m', '15m', '1h', '4h', '1d'] as const;
type OrderSide = 'buy' | 'sell';
type OrderType = 'LIMIT' | 'MARKET';

function parsePositiveNumber(value: string) {
  const parsed = Number(value);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
}

function TradingViewChart() {
  const [loaded, setLoaded] = useState(false);
  const widgetRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    const container = widgetRef.current;
    if (!container) {
      return undefined;
    }
    container.innerHTML = '<div class="tradingview-widget-container__widget"></div>';
    const script = document.createElement('script');
    script.src = 'https://s3.tradingview.com/external-embedding/embed-widget-advanced-chart.js';
    script.async = true;
    script.innerHTML = JSON.stringify({
      autosize: true,
      symbol: 'BINANCE:ETHUSDT',
      interval: '15',
      timezone: 'Asia/Shanghai',
      theme: 'dark',
      style: '1',
      locale: 'zh_CN',
      backgroundColor: '#15171a',
      gridColor: 'rgba(43, 49, 57, 0.65)',
      hide_top_toolbar: false,
      hide_side_toolbar: true,
      allow_symbol_change: true,
      save_image: false,
      calendar: false,
      support_host: 'https://www.tradingview.com',
    });
    script.onload = () => setLoaded(true);
    container.appendChild(script);
    const timer = window.setTimeout(() => setLoaded(true), 5000);
    return () => {
      window.clearTimeout(timer);
      container.innerHTML = '';
    };
  }, []);

  return (
    <div className="gate-chart-wrap">
      {!loaded && (
        <div className="gate-empty">正在加载 K 线 · ETH-USDT</div>
      )}
      <div className="tradingview-widget-container" ref={widgetRef} />
      {loaded && (
        <a className="gate-chart-fallback" href="https://www.tradingview.com/chart/?symbol=BINANCE%3AETHUSDT" target="_blank" rel="noreferrer">
          打开 TradingView
        </a>
      )}
    </div>
  );
}

export default function CustodyExchangePage() {
  const { loggedIn } = useGateAuth();
  const [book, setBook] = useState<{ asks: BookRow[]; bids: BookRow[] }>({ asks: [], bids: [] });
  const [marketStats, setMarketStats] = useState<MarketStats | null>(null);
  const [recentTrades, setRecentTrades] = useState<RecentTrade[]>([]);
  const [price, setPrice] = useState('');
  const priceTouchedRef = useRef(false);
  const [quantity, setQuantity] = useState('1.25');
  const [apiState, setApiState] = useState('正在连接撮合引擎...');
  const [pushState, setPushState] = useState('正在连接 WuKongIM...');
  const [submitting, setSubmitting] = useState(false);
  const [side, setSide] = useState<OrderSide>('buy');
  const [orderType, setOrderType] = useState<OrderType>('LIMIT');
  const [timeframe, setTimeframe] = useState<(typeof TIMEFRAMES)[number]>('15m');

  const midPrice = useMemo(() => formatPrice(marketStats?.lastPrice), [marketStats?.lastPrice]);
  const spreadLabel = useMemo(() => formatPrice(marketStats?.spread, 4), [marketStats?.spread]);
  const canTrade = loggedIn;
  const priceTrend = marketStats?.bestBid && marketStats?.bestAsk && marketStats.bestBid >= (marketStats.lastPrice ?? 0) ? 'up' : 'down';
  const defaultOrderPrice = side === 'buy' ? marketStats?.bestAsk : marketStats?.bestBid;
  const estimatedPrice = orderType === 'MARKET' ? defaultOrderPrice : parsePositiveNumber(price);
  const estimatedAmount = estimatedPrice != null && parsePositiveNumber(quantity) != null
    ? estimatedPrice * Number(quantity)
    : null;
  const pricePlaceholder = side === 'buy' ? '按当前卖一估算' : '按当前买一估算';
  const submitLabel = canTrade
    ? `${side === 'buy' ? '买入' : '卖出'} ETH · ${orderType === 'LIMIT' ? '限价' : '市价'}`
    : '登录';

  const refreshMarket = async (nextState?: string) => {
    const [snapshot, trades] = await Promise.all([
      fetchMarketSnapshot(ACTIVE_SYMBOL, 12),
      fetchRecentTrades(ACTIVE_SYMBOL, 20),
    ]);
    const stats = computeMarketStats(snapshot);
    setBook({
      asks: snapshotToRows(snapshot.asks).reverse(),
      bids: snapshotToRows(snapshot.bids),
    });
    setMarketStats(stats);
    setRecentTrades(tradesToRows(trades));
    const nextDefaultPrice = side === 'buy' ? stats.bestAsk : stats.bestBid;
    if (!priceTouchedRef.current && nextDefaultPrice != null) {
      setPrice(nextDefaultPrice.toString());
    }
    setApiState(nextState ?? `撮合引擎 · 买一 ${formatPrice(stats.bestBid, 2)} / 卖一 ${formatPrice(stats.bestAsk, 2)}`);
  };

  const switchSide = (nextSide: OrderSide) => {
    setSide(nextSide);
    priceTouchedRef.current = false;
    const nextPrice = nextSide === 'buy' ? marketStats?.bestAsk : marketStats?.bestBid;
    if (nextPrice != null) {
      setPrice(nextPrice.toString());
    }
  };

  const switchOrderType = (nextOrderType: OrderType) => {
    setOrderType(nextOrderType);
    if (nextOrderType === 'LIMIT') {
      priceTouchedRef.current = false;
      if (defaultOrderPrice != null) {
        setPrice(defaultOrderPrice.toString());
      }
    }
  };

  useEffect(() => {
    refreshMarket().catch((error) => {
      setApiState(`API 未连接：${error instanceof Error ? error.message : 'unknown error'}`);
    });
    const timer = window.setInterval(() => {
      refreshMarket().catch(() => undefined);
    }, MARKET_POLL_MS);
    let socket: WebSocket | undefined;
    fetchWukongImConfig()
      .then((config) => {
        socket = connectWukongIm(config, setPushState);
      })
      .catch((error) => setPushState(`WuKongIM：${error instanceof Error ? error.message : 'error'}`));
    return () => {
      window.clearInterval(timer);
      socket?.close();
    };
  }, []);

  const handleSubmit = async () => {
    if (!canTrade || !accessToken()) {
      signInWithSupabase();
      return;
    }
    const parsedQuantity = parsePositiveNumber(quantity);
    const parsedPrice = parsePositiveNumber(price);
    if (parsedQuantity == null) {
      setApiState('请输入大于 0 的 ETH 数量');
      return;
    }
    if (orderType === 'LIMIT' && parsedPrice == null) {
      setApiState('限价单需要输入大于 0 的价格');
      return;
    }
    if (orderType === 'MARKET' && defaultOrderPrice == null) {
      setApiState('盘口暂无对手价，暂不能提交市价单');
      return;
    }
    setSubmitting(true);
    try {
      const result = await submitOrder({
        symbol: ACTIVE_SYMBOL,
        side: side === 'buy' ? 'BUY' : 'SELL',
        type: orderType,
        ...(orderType === 'LIMIT' ? { price } : {}),
        quantity,
        allowExternalLiquidity: false,
      });
      await refreshMarket(`订单 ${result.order.orderId} ${result.order.type} ${result.order.status}`);
    } catch (error) {
      setApiState(`下单失败：${error instanceof Error ? error.message : 'unknown error'}`);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <GateShell activeNav="trade">
      <section className="gate-ticker" id="spot">
        <div className="gate-symbol-block">
          <strong>{ACTIVE_SYMBOL.replace('-', '/')}</strong>
          <span>测试网 · Sepolia</span>
        </div>
        <div className="gate-price-block">
          <strong className={priceTrend}>{midPrice}</strong>
          <em className={priceTrend}>价差 {spreadLabel}</em>
        </div>
        <div className="gate-stats">
          <div className="gate-stat">
            <span>买一</span>
            <strong>{formatPrice(marketStats?.bestBid, 2)}</strong>
          </div>
          <div className="gate-stat">
            <span>卖一</span>
            <strong>{formatPrice(marketStats?.bestAsk, 2)}</strong>
          </div>
          <div className="gate-stat">
            <span>盘口档位</span>
            <strong>{book.bids.length + book.asks.length}</strong>
          </div>
          <div className="gate-stat">
            <span>推送</span>
            <strong>{pushState.includes('已连接') ? '在线' : '离线'}</strong>
          </div>
          <div className="gate-stat">
            <span>API</span>
            <strong>{apiState.includes('未连接') ? '离线' : '在线'}</strong>
          </div>
        </div>
      </section>

      <section className="gate-main">
        <div className="gate-panel">
          <div className="gate-panel-head">
            <strong>图表</strong>
            <span>TradingView · 参考行情</span>
          </div>
          <div className="gate-timeframes">
            {TIMEFRAMES.map((item) => (
              <button
                key={item}
                className={timeframe === item ? 'active' : undefined}
                onClick={() => setTimeframe(item)}
              >
                {item}
              </button>
            ))}
          </div>
          <TradingViewChart />
        </div>

        <aside className="gate-panel" id="matching">
          <div className="gate-panel-head">
            <strong>订单簿</strong>
            <span>撮合引擎</span>
          </div>
          <div className="gate-book-table">
            <div className="gate-book-head">
              <span>价格(USDT)</span>
              <span>数量(ETH)</span>
              <span>累计</span>
            </div>
            {book.asks.map((row) => (
              <div className="gate-book-row ask" key={`ask-${row.rawPrice}`}>
                <i style={{ width: `${row.depth}%` }} />
                <span>{row.price}</span>
                <span>{row.amount}</span>
                <span>{row.total}</span>
              </div>
            ))}
            <div className="gate-mid-price">
              <strong>{midPrice}</strong>
              <em>≈ ${midPrice.replace(/,/g, '')}</em>
            </div>
            {book.bids.map((row) => (
              <div className="gate-book-row bid" key={`bid-${row.rawPrice}`}>
                <i style={{ width: `${row.depth}%` }} />
                <span>{row.price}</span>
                <span>{row.amount}</span>
                <span>{row.total}</span>
              </div>
            ))}
          </div>
          <div className="gate-trades">
            <div className="gate-panel-head">
              <strong>最新成交</strong>
              <span>实时</span>
            </div>
            {recentTrades.length === 0 ? (
              <div className="gate-empty">暂无成交</div>
            ) : (
              recentTrades.slice(0, 8).map((trade) => (
                <div className="gate-book-row" key={`${trade.time}-${trade.price}`}>
                  <span className={trade.side === 'buy' ? 'up' : 'down'} style={{ color: trade.side === 'buy' ? 'var(--gate-up)' : 'var(--gate-down)' }}>
                    {trade.price}
                  </span>
                  <span>{trade.amount}</span>
                  <span>{trade.time}</span>
                </div>
              ))
            )}
          </div>
        </aside>

        <aside className="gate-panel gate-trade-panel">
          <div className="gate-trade-tabs">
            <button className="active">现货</button>
            <button disabled>杠杆</button>
            <button disabled>网格</button>
          </div>
          <div className="gate-side-tabs">
            <button className={`buy${side === 'buy' ? ' active' : ''}`} onClick={() => switchSide('buy')}>买入</button>
            <button className={`sell${side === 'sell' ? ' active' : ''}`} onClick={() => switchSide('sell')}>卖出</button>
          </div>
          <div className="gate-type-tabs">
            <button className={orderType === 'LIMIT' ? 'active' : undefined} onClick={() => switchOrderType('LIMIT')}>限价</button>
            <button className={orderType === 'MARKET' ? 'active' : undefined} onClick={() => switchOrderType('MARKET')}>市价</button>
            <button disabled>条件单</button>
          </div>
          {!canTrade && (
            <div className="gate-login-hint">
              登录后可提交订单。你可以先浏览 K 线、订单簿和最新成交。
            </div>
          )}
          <div className="gate-form">
            <label>
              价格 (USDT)
              <input
                value={orderType === 'MARKET' ? '' : price}
                placeholder={orderType === 'MARKET' ? pricePlaceholder : undefined}
                disabled={!canTrade || orderType === 'MARKET'}
                onChange={(event) => {
                  priceTouchedRef.current = true;
                  setPrice(event.target.value);
                }}
              />
            </label>
            <label>
              数量 (ETH)
              <input value={quantity} disabled={!canTrade} onChange={(event) => setQuantity(event.target.value)} />
            </label>
            <label>
              {orderType === 'MARKET' ? '预估交易额' : '交易额'}
              <input
                readOnly
                value={estimatedAmount == null ? '-- USDT' : `${estimatedAmount.toLocaleString(undefined, { maximumFractionDigits: 2 })} USDT`}
              />
            </label>
            <div className="gate-order-note">
              <strong>{orderType === 'LIMIT' ? '限价单' : '市价单'}</strong>
              <span>
                {orderType === 'LIMIT'
                  ? '按指定价格进入订单簿，未立即成交的剩余数量会继续挂单。'
                  : `按当前${side === 'buy' ? '卖一' : '买一'}优先撮合，剩余数量不会挂单。`}
              </span>
            </div>
            <button
              className={`gate-submit ${canTrade ? side : 'login'}`}
              onClick={handleSubmit}
              disabled={submitting}
            >
              {submitting ? '提交中...' : submitLabel}
            </button>
            {!canTrade && (
              <button className="gate-submit login" onClick={() => signInWithSupabase()}>
                GitHub 授权登录
              </button>
            )}
          </div>
          <div className="gate-form-meta">
            <span>{canTrade ? '可用 USDT 12,480.00' : '登录后显示可用余额'}</span>
            <span>{orderType === 'MARKET' ? `${side === 'buy' ? '参考卖一' : '参考买一'} ${formatPrice(defaultOrderPrice, 2)}` : `委托价 ${formatPrice(parsePositiveNumber(price), 2)}`}</span>
            <span>{apiState}</span>
            <span>{pushState}</span>
          </div>
        </aside>
      </section>
    </GateShell>
  );
}
