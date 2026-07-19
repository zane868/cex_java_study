import {
  ArrowLeftRight,
  BarChart3,
  Camera,
  ChevronDown,
  Maximize2,
  Pencil,
  Redo2,
  Settings,
  Star,
  Undo2,
  Wifi,
} from 'lucide-react';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { GateShell } from '@/components/GateShell';
import { MarketDepthChart } from '@/components/trade/MarketDepthChart';
import { OrderBookPanel } from '@/components/trade/OrderBookPanel';
import { TradeLowerPanel } from '@/components/trade/TradeLowerPanel';
import { TradeTicket, type OrderSide, type OrderType } from '@/components/trade/TradeTicket';
import { TRADE_TIMEFRAMES, TradingViewChart, type TradeTimeframe } from '@/components/trade/TradingViewChart';
import { useGateAuth } from '@/hooks/useGateAuth';
import {
  DEFAULT_TRADE_SYMBOL,
  computeMarketStats,
  fetchDemoMarketMakerStatuses,
  fetchMarketSnapshot,
  fetchRecentTrades,
  formatPrice,
  snapshotToRows,
  submitOrder,
  tradeMarkets,
  tradesToRows,
  type BookRow,
  type DemoMarketMakerStatus,
  type MarketStats,
  type RecentTrade,
} from '@/services/market';
import { accessToken, signInWithSupabase } from '@/services/auth';
import { validateOrder } from '@/services/order-validation';
import { connectWukongIm, fetchWukongImConfig } from '@/services/wukongim';

const MARKET_POLL_MS = 2000;
const SIMULATED_QUOTE_BALANCE = 12_480;
const CHART_TABS = ['K线', '信息', '深度', '交易数据'] as const;
type ChartTab = (typeof CHART_TABS)[number];

const FOOTER_MARKET_CHANGES: Record<string, number> = {
  'ETH-USDT': 0.94,
  'BTC-USDT': 1.73,
  'SOL-USDT': 0.51,
  'TRX-USDT': -0.36,
  'LINK-USDT': 2.12,
  'USDC-USDT': 0.02,
};

function parsePositiveNumber(value: string) {
  const parsed = Number(value);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
}

export default function CustodyExchangePage() {
  const { loggedIn } = useGateAuth();
  const [activeSymbol, setActiveSymbol] = useState(DEFAULT_TRADE_SYMBOL);
  const activeSymbolRef = useRef(DEFAULT_TRADE_SYMBOL);
  const activeMarket = tradeMarkets.find((market) => market.symbol === activeSymbol) ?? tradeMarkets[0];
  const [book, setBook] = useState<{ asks: BookRow[]; bids: BookRow[] }>({ asks: [], bids: [] });
  const [marketStats, setMarketStats] = useState<MarketStats | null>(null);
  const [recentTrades, setRecentTrades] = useState<RecentTrade[]>([]);
  const [price, setPrice] = useState('');
  const priceTouchedRef = useRef(false);
  const [quantity, setQuantity] = useState(activeMarket.defaultQuantity);
  const [apiState, setApiState] = useState('正在连接撮合引擎...');
  const [pushState, setPushState] = useState('正在连接 WuKongIM...');
  const [submitting, setSubmitting] = useState(false);
  const [side, setSide] = useState<OrderSide>('buy');
  const [orderType, setOrderType] = useState<OrderType>('LIMIT');
  const [timeframe, setTimeframe] = useState<TradeTimeframe>('15分');
  const [chartTab, setChartTab] = useState<ChartTab>('K线');
  const [marketMenuOpen, setMarketMenuOpen] = useState(false);
  const [marketStatuses, setMarketStatuses] = useState<Record<string, DemoMarketMakerStatus>>({});
  const marketMakerStatus = marketStatuses[activeSymbol] ?? null;

  const midPrice = useMemo(
    () => formatPrice(marketStats?.lastPrice, activeMarket.priceDigits),
    [activeMarket.priceDigits, marketStats?.lastPrice],
  );
  const defaultOrderPrice = side === 'buy' ? marketStats?.bestAsk : marketStats?.bestBid;
  const estimatedPrice = orderType === 'MARKET' ? defaultOrderPrice : parsePositiveNumber(price);
  const orderValidation = useMemo(() => validateOrder({
    baseAsset: activeMarket.base,
    baseBalance: activeMarket.availableBase,
    orderType,
    price,
    priceDigits: activeMarket.priceDigits,
    quantity,
    quantityDigits: activeMarket.quantityDigits,
    quoteAsset: activeMarket.quote,
    quoteBalance: SIMULATED_QUOTE_BALANCE,
    referencePrice: defaultOrderPrice,
    side,
    symbol: activeMarket.symbol,
    supportedSymbols: tradeMarkets.map((market) => market.symbol),
  }), [activeMarket, defaultOrderPrice, orderType, price, quantity, side]);
  const estimatedAmount = orderValidation.estimatedAmount;
  const referencePrice = marketStats?.lastPrice ?? 0;
  const sampleHigh = referencePrice > 0 ? referencePrice * 1.018 : null;
  const sampleLow = referencePrice > 0 ? referencePrice * 0.982 : null;
  const recentVolume = recentTrades.reduce((total, trade) => total + Number(trade.amount.replace(/,/g, '')), 0);
  const priceTick = (10 ** -activeMarket.priceDigits).toFixed(activeMarket.priceDigits);
  const oldestRecentPrice = parsePositiveNumber(recentTrades.at(-1)?.price.replace(/,/g, '') ?? '');
  const recentChange = referencePrice > 0 && oldestRecentPrice != null
    ? (referencePrice - oldestRecentPrice) / oldestRecentPrice * 100
    : 0;
  const simulatedBaseVolume = recentVolume * 1000;
  const simulatedQuoteVolume = simulatedBaseVolume * referencePrice;
  const fundingSeconds = 8 * 60 * 60 - Math.floor(Date.now() / 1000) % (8 * 60 * 60);
  const fundingCountdown = [
    Math.floor(fundingSeconds / 3600),
    Math.floor(fundingSeconds % 3600 / 60),
    fundingSeconds % 60,
  ].map((value) => value.toString().padStart(2, '0')).join(':');

  const refreshMarket = useCallback(async (nextState?: string) => {
    const requestedSymbol = activeMarket.symbol;
    const [snapshotResult, tradesResult, makerStatusesResult] = await Promise.allSettled([
      fetchMarketSnapshot(requestedSymbol, 12),
      fetchRecentTrades(requestedSymbol, 24),
      fetchDemoMarketMakerStatuses(),
    ]);
    if (activeSymbolRef.current !== requestedSymbol) {
      return;
    }
    if (snapshotResult.status === 'rejected') {
      throw snapshotResult.reason;
    }
    const snapshot = snapshotResult.value;
    const stats = computeMarketStats(snapshot);
    setBook({
      asks: snapshotToRows(snapshot.asks, activeMarket.priceDigits, activeMarket.quantityDigits).reverse(),
      bids: snapshotToRows(snapshot.bids, activeMarket.priceDigits, activeMarket.quantityDigits),
    });
    setMarketStats(stats);
    setRecentTrades(tradesResult.status === 'fulfilled'
      ? tradesToRows(tradesResult.value, activeMarket.priceDigits, activeMarket.quantityDigits)
      : []);
    const nextStatuses = makerStatusesResult.status === 'fulfilled' ? makerStatusesResult.value : [];
    if (nextStatuses.length > 0) {
      setMarketStatuses(Object.fromEntries(nextStatuses.map((status) => [status.symbol, status])));
    }
    const nextMakerStatus = nextStatuses.find((status) => status.symbol === requestedSymbol) ?? null;
    const nextDefaultPrice = side === 'buy' ? stats.bestAsk : stats.bestBid;
    if (!priceTouchedRef.current && nextDefaultPrice != null) {
      setPrice(nextDefaultPrice.toString());
    }
    const referenceSource = nextMakerStatus?.source === 'OKX_PUBLIC_TICKER' ? 'OKX 实时参考' : '最近基准价';
    setApiState(nextState ?? `撮合引擎已连接 · ${referenceSource}`);
  }, [activeMarket.priceDigits, activeMarket.quantityDigits, activeMarket.symbol, side]);

  useEffect(() => {
    refreshMarket().catch((error) => {
      setApiState(`API 未连接：${error instanceof Error ? error.message : 'unknown error'}`);
    });
    const timer = window.setInterval(() => {
      refreshMarket().catch(() => undefined);
    }, MARKET_POLL_MS);
    return () => window.clearInterval(timer);
  }, [refreshMarket]);

  useEffect(() => {
    let socket: WebSocket | undefined;
    fetchWukongImConfig()
      .then((config) => {
        socket = connectWukongIm(config, setPushState);
      })
      .catch((error) => setPushState(`WuKongIM：${error instanceof Error ? error.message : 'error'}`));
    return () => socket?.close();
  }, []);

  const switchSide = (nextSide: OrderSide) => {
    setSide(nextSide);
    priceTouchedRef.current = false;
    const nextPrice = nextSide === 'buy' ? marketStats?.bestAsk : marketStats?.bestBid;
    if (nextPrice != null) {
      setPrice(nextPrice.toString());
    }
  };

  const switchMarket = (symbol: string) => {
    const nextMarket = tradeMarkets.find((market) => market.symbol === symbol);
    if (!nextMarket) {
      return;
    }
    setMarketMenuOpen(false);
    if (nextMarket.symbol === activeSymbol) {
      return;
    }
    activeSymbolRef.current = nextMarket.symbol;
    priceTouchedRef.current = false;
    setActiveSymbol(nextMarket.symbol);
    setBook({ asks: [], bids: [] });
    setMarketStats(null);
    setRecentTrades([]);
    setPrice('');
    setQuantity(nextMarket.defaultQuantity);
    setApiState(`正在切换至 ${nextMarket.compactSymbol}...`);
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

  const handlePercentChange = (percent: number) => {
    if (percent === 0) {
      setQuantity('');
      return;
    }
    if (side === 'sell') {
      setQuantity((activeMarket.availableBase * percent / 100).toFixed(activeMarket.quantityDigits));
      return;
    }
    const effectivePrice = estimatedPrice ?? defaultOrderPrice;
    if (effectivePrice != null && effectivePrice > 0) {
      setQuantity((SIMULATED_QUOTE_BALANCE * percent / 100 / effectivePrice).toFixed(activeMarket.quantityDigits));
    }
  };

  const handleSubmit = async () => {
    if (submitting) {
      return;
    }
    if (!loggedIn || !accessToken()) {
      signInWithSupabase();
      return;
    }
    if (!orderValidation.valid || !orderValidation.normalizedQuantity) {
      setApiState(orderValidation.quantityError ?? orderValidation.priceError ?? orderValidation.error ?? '请检查订单信息');
      return;
    }
    setSubmitting(true);
    try {
      const result = await submitOrder({
        symbol: activeMarket.symbol,
        side: side === 'buy' ? 'BUY' : 'SELL',
        type: orderType,
        ...(orderType === 'LIMIT' && orderValidation.normalizedPrice
          ? { price: orderValidation.normalizedPrice }
          : {}),
        quantity: orderValidation.normalizedQuantity,
        allowExternalLiquidity: false,
      });
      await refreshMarket(`订单 ${result.order.orderId} · ${result.order.status}`);
    } catch (error) {
      setApiState(`下单失败：${error instanceof Error ? error.message : 'unknown error'}`);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <GateShell activeNav="trade">
      <div className="bmtrade-page">
        <section className="bmtrade-market-strip" aria-label="市场快捷行情">
          {tradeMarkets.map((market) => {
            const status = marketStatuses[market.symbol];
            const displayedPrice = market.symbol === activeSymbol
              ? midPrice
              : formatPrice(parsePositiveNumber(status?.referencePrice ?? ''), market.priceDigits);
            return (
            <button key={market.symbol} className={market.symbol === activeSymbol ? 'active' : undefined} onClick={() => switchMarket(market.symbol)}>
              {market.compactSymbol} <span className={status?.running ? 'up' : undefined}>{displayedPrice}</span>
            </button>
            );
          })}
        </section>

        <section className="bmtrade-instrument-bar">
          <div className="bmtrade-symbol-picker">
            <button onClick={() => setMarketMenuOpen((open) => !open)} aria-expanded={marketMenuOpen}>
              <img src={activeMarket.logo} alt={activeMarket.base} />
              <span><strong>{activeMarket.compactSymbol} <ArrowLeftRight size={15} /></strong><small>模拟现货</small></span>
              <ChevronDown size={14} />
            </button>
            {marketMenuOpen && (
              <div className="bmtrade-symbol-menu">
                <strong>交易对</strong>
                {tradeMarkets.map((market) => (
                  <button key={market.symbol} className={market.symbol === activeSymbol ? 'active' : undefined} onClick={() => switchMarket(market.symbol)}>
                    <img src={market.logo} alt="" />
                    <span>{market.base}/{market.quote}<small>OKX 行情 · 后端撮合</small></span>
                    <em>{market.symbol === activeSymbol
                      ? midPrice
                      : formatPrice(parsePositiveNumber(marketStatuses[market.symbol]?.referencePrice ?? ''), market.priceDigits)}</em>
                  </button>
                ))}
              </div>
            )}
          </div>
          <div className="bmtrade-live-price">
            <strong>{midPrice}</strong>
            <span className={recentChange < 0 ? 'down' : 'up'}>{recentChange >= 0 ? '+' : ''}{recentChange.toFixed(2)}%</span>
          </div>
          <div className="bmtrade-instrument-stats">
            <div><span>标记价格</span><strong>{formatPrice(marketStats?.lastPrice, activeMarket.priceDigits)}</strong></div>
            <div><span>指数价格</span><strong>{formatPrice(parsePositiveNumber(marketMakerStatus?.referencePrice ?? ''), activeMarket.priceDigits)}</strong></div>
            <div><span>24h最高价</span><strong>{formatPrice(sampleHigh, activeMarket.priceDigits)}</strong></div>
            <div><span>24h最低价</span><strong>{formatPrice(sampleLow, activeMarket.priceDigits)}</strong></div>
            <div><span>24h成交量({activeMarket.base})</span><strong>{formatPrice(simulatedBaseVolume, 2)}</strong></div>
            <div><span>24h成交量({activeMarket.quote})</span><strong>{formatPrice(simulatedQuoteVolume, 2)}</strong></div>
            <div className="bmtrade-funding-stat"><span>模拟费率 / 倒计时</span><strong>+0.0100% / {fundingCountdown}</strong></div>
          </div>
        </section>

        <div className="bmtrade-workspace-grid">
          <section className="bmtrade-panel bmtrade-chart-panel">
            <div className="bmtrade-chart-tabs" role="tablist" aria-label="图表视图">
              {CHART_TABS.map((tab) => (
                <button key={tab} role="tab" aria-selected={chartTab === tab} className={chartTab === tab ? 'active' : undefined} onClick={() => setChartTab(tab)}>{tab}</button>
              ))}
            </div>
            {chartTab === 'K线' && (
              <>
                <div className="bmtrade-chart-toolbar">
                  {TRADE_TIMEFRAMES.map((item) => (
                    <button key={item} className={timeframe === item ? 'active' : undefined} onClick={() => setTimeframe(item)}>{item}</button>
                  ))}
                  <i />
                  <button className="icon" aria-label="撤销"><Undo2 size={14} /></button>
                  <button className="icon" aria-label="重做"><Redo2 size={14} /></button>
                  <button className="icon" aria-label="行情指标"><BarChart3 size={15} /></button>
                  <button className="icon" aria-label="K线设置"><Settings size={14} /></button>
                  <button className="icon" aria-label="绘图"><Pencil size={14} /></button>
                  <div className="bmtrade-chart-toolbar-end">
                    <button>最新价格 <ChevronDown size={12} /></button>
                    <button className="icon" aria-label="图表设置"><Settings size={15} /></button>
                    <button className="icon" aria-label="图表截图"><Camera size={15} /></button>
                    <button className="icon" aria-label="全屏"><Maximize2 size={15} /></button>
                  </div>
                </div>
                <TradingViewChart currentPrice={marketStats?.lastPrice} priceDigits={activeMarket.priceDigits} symbol={activeMarket.compactSymbol} timeframe={timeframe} />
              </>
            )}
            {chartTab === '信息' && (
              <div className="bmtrade-chart-info">
                <h3>{activeMarket.base} / {activeMarket.quote} 模拟现货</h3>
                <p>本交易台连接本地撮合引擎，并使用 OKX 公共行情作为做市参考。页面资产与成交均为教学演示。</p>
                <dl><div><dt>撮合模式</dt><dd>价格优先 / 时间优先</dd></div><div><dt>价格精度</dt><dd>{priceTick} {activeMarket.quote}</dd></div><div><dt>数量精度</dt><dd>{activeMarket.quantityDigits} 位 {activeMarket.base}</dd></div></dl>
              </div>
            )}
            {chartTab === '深度' && (
              <MarketDepthChart
                asks={book.asks}
                baseAsset={activeMarket.base}
                bids={book.bids}
                midPrice={marketStats?.midPrice}
                priceDigits={activeMarket.priceDigits}
                quoteAsset={activeMarket.quote}
              />
            )}
            {chartTab === '交易数据' && (
              <div className="bmtrade-history-table chart-data"><div><span>方向</span><span>价格</span><span>数量</span><span>时间</span></div>{recentTrades.slice(0, 12).map((trade) => <div key={trade.tradeId}><span className={trade.side === 'buy' ? 'up' : 'down'}>{trade.side === 'buy' ? '买入' : '卖出'}</span><span>{trade.price}</span><span>{trade.amount}</span><span>{trade.time}</span></div>)}</div>
            )}
          </section>

          <OrderBookPanel asks={book.asks} baseAsset={activeMarket.base} bids={book.bids} loading={marketStats == null} midPrice={midPrice} marketMakerStatus={marketMakerStatus} priceTick={priceTick} quoteAsset={activeMarket.quote} recentTrades={recentTrades} />
          <TradeTicket
            apiState={apiState}
            baseAsset={activeMarket.base}
            baseBalance={activeMarket.availableBase}
            canTrade={loggedIn}
            defaultOrderPrice={defaultOrderPrice}
            estimatedAmount={estimatedAmount}
            marketMakerStatus={marketMakerStatus}
            orderType={orderType}
            price={price}
            priceDigits={activeMarket.priceDigits}
            priceError={orderValidation.priceError}
            pushState={pushState}
            quoteAsset={activeMarket.quote}
            quoteBalance={SIMULATED_QUOTE_BALANCE}
            quantity={quantity}
            quantityDigits={activeMarket.quantityDigits}
            quantityError={orderValidation.quantityError}
            side={side}
            submitting={submitting}
            validationError={orderValidation.error}
            validOrder={orderValidation.valid}
            onOrderTypeChange={switchOrderType}
            onPercentChange={handlePercentChange}
            onPriceChange={(value) => { priceTouchedRef.current = true; setPrice(value); }}
            onQuantityChange={setQuantity}
            onSideChange={switchSide}
            onSubmit={handleSubmit}
          />
          <TradeLowerPanel
            loggedIn={loggedIn}
            marketMakerStatuses={Object.values(marketStatuses)}
            symbol={activeMarket.symbol}
          />
          <aside className="bmtrade-panel bmtrade-account-summary">
            <strong>账户概览</strong>
            <div><span>可用 USDT</span><b>{loggedIn ? SIMULATED_QUOTE_BALANCE.toLocaleString(undefined, { minimumFractionDigits: 2 }) : '--'}</b></div>
            <div><span>可用 {activeMarket.base}</span><b>{loggedIn ? activeMarket.availableBase.toLocaleString() : '--'}</b></div>
            <div><span>冻结资产</span><b>{loggedIn ? '2,500.00 USDT' : '--'}</b></div>
            <small>所有余额均为测试环境模拟资产</small>
          </aside>
        </div>

        <footer className="bmtrade-status-bar">
          <span className="online"><Wifi size={13} /> 系统连接正常</span>
          <i />
          {tradeMarkets.map((market) => {
            const change = FOOTER_MARKET_CHANGES[market.symbol] ?? 0;
            return (
              <button key={market.symbol} onClick={() => switchMarket(market.symbol)}>
                {market.compactSymbol}
                <b className={change >= 0 ? 'up' : 'down'}>{change >= 0 ? '+' : ''}{change.toFixed(2)}%</b>
                <em>{formatPrice(parsePositiveNumber(marketStatuses[market.symbol]?.referencePrice ?? ''), market.priceDigits)}</em>
              </button>
            );
          })}
          <span className="bmtrade-status-end"><Star size={12} /> 模拟交易教学环境</span>
        </footer>
      </div>
    </GateShell>
  );
}
