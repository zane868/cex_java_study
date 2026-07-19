import { ArrowLeftRight, BarChart3, Camera, ChevronDown, Maximize2, Pencil, Redo2, Settings, Star, Undo2, Wifi } from 'lucide-react';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { GateShell } from '@/components/GateShell';
import { MarketDepthChart } from '@/components/trade/MarketDepthChart';
import { OrderBookPanel } from '@/components/trade/OrderBookPanel';
import { PerpetualLowerPanel } from '@/components/trade/PerpetualLowerPanel';
import { PerpetualTicket } from '@/components/trade/PerpetualTicket';
import { TRADE_TIMEFRAMES, TradingViewChart, type TradeTimeframe } from '@/components/trade/TradingViewChart';
import { useGateAuth } from '@/hooks/useGateAuth';
import { usePerpetualAccount } from '@/hooks/usePerpetualAccount';
import { accessToken, signInWithSupabase } from '@/services/auth';
import {
  computeMarketStats,
  fetchMarketSnapshot,
  fetchRecentTrades,
  formatPrice,
  snapshotToRows,
  tradeMarkets,
  tradesToRows,
  type BookRow,
  type MarketStats,
  type RecentTrade,
  type TradeMarket,
} from '@/services/market';
import {
  fetchPerpetualContracts,
  submitPerpetualOrder,
  type PerpetualContract,
} from '@/services/perpetual';

const PERPETUAL_MARKETS = tradeMarkets.filter((market) => market.base !== 'USDC');
const DEFAULT_MARKET = PERPETUAL_MARKETS.find((market) => market.base === 'BTC') ?? PERPETUAL_MARKETS[0];
const MARKET_POLL_MS = 2500;
const CONTRACT_POLL_MS = 10000;
const CHART_TABS = ['K线', '信息', '深度', '交易数据'] as const;
type ChartTab = (typeof CHART_TABS)[number];

export default function FuturesPage() {
  const { loggedIn } = useGateAuth();
  const perpetualAccount = usePerpetualAccount(loggedIn);
  const [activeMarket, setActiveMarket] = useState<TradeMarket>(DEFAULT_MARKET);
  const activeSymbolRef = useRef(DEFAULT_MARKET.symbol);
  const [contracts, setContracts] = useState<PerpetualContract[]>([]);
  const [book, setBook] = useState<{ asks: BookRow[]; bids: BookRow[] }>({ asks: [], bids: [] });
  const [marketStats, setMarketStats] = useState<MarketStats | null>(null);
  const [recentTrades, setRecentTrades] = useState<RecentTrade[]>([]);
  const [price, setPrice] = useState('');
  const priceTouchedRef = useRef(false);
  const [quantity, setQuantity] = useState(DEFAULT_MARKET.defaultQuantity);
  const [action, setAction] = useState<'OPEN' | 'CLOSE'>('OPEN');
  const [direction, setDirection] = useState<'LONG' | 'SHORT'>('LONG');
  const [orderType, setOrderType] = useState<'LIMIT' | 'MARKET'>('LIMIT');
  const [leverage, setLeverage] = useState(10);
  const [submitting, setSubmitting] = useState(false);
  const [apiState, setApiState] = useState('正在连接永续合约服务...');
  const [timeframe, setTimeframe] = useState<TradeTimeframe>('15分');
  const [chartTab, setChartTab] = useState<ChartTab>('K线');
  const [marketMenuOpen, setMarketMenuOpen] = useState(false);

  const perpetualSymbol = `${activeMarket.symbol}-SWAP`;
  const contract = contracts.find((item) => item.symbol === perpetualSymbol) ?? null;
  const priceDigits = contract?.priceScale ?? activeMarket.priceDigits;
  const quantityDigits = contract?.quantityScale ?? activeMarket.quantityDigits;
  const markPrice = contract?.markPrice ?? marketStats?.lastPrice ?? null;
  const isBuyOrder = (action === 'OPEN' && direction === 'LONG') || (action === 'CLOSE' && direction === 'SHORT');
  const defaultOrderPrice = isBuyOrder ? contract?.bestAsk : contract?.bestBid;
  const effectivePrice = orderType === 'MARKET' ? defaultOrderPrice ?? markPrice : positiveNumber(price);
  const quantityNumber = positiveNumber(quantity);
  const estimatedNotional = effectivePrice != null && quantityNumber != null ? effectivePrice * quantityNumber : null;
  const estimatedMargin = action === 'OPEN' && estimatedNotional != null ? estimatedNotional / leverage : action === 'CLOSE' ? 0 : null;
  const estimatedFee = estimatedNotional != null && contract ? estimatedNotional * contract.takerFeeRate : null;
  const activePosition = perpetualAccount.account?.positions.find((position) => position.symbol === perpetualSymbol && position.side === direction);
  const closeableQuantity = activePosition ? Math.max(0, activePosition.quantity - activePosition.frozenQuantity) : 0;
  const validationError = useMemo(() => {
    if (!contract) return '合约配置同步中';
    if (contract.status !== 'ACTIVE' || contract.markPrice == null) return contract.error ?? '标记价格不可用';
    if (quantityNumber == null) return '请输入大于 0 的数量';
    if (decimalPlaces(quantity) > quantityDigits) return `数量最多支持 ${quantityDigits} 位小数`;
    if (orderType === 'LIMIT') {
      if (positiveNumber(price) == null) return '请输入有效委托价格';
      if (decimalPlaces(price) > priceDigits) return `价格最多支持 ${priceDigits} 位小数`;
    }
    if (leverage < 1 || leverage > contract.maxLeverage) return `杠杆范围为 1–${contract.maxLeverage}x`;
    if (action === 'OPEN') {
      const required = (estimatedMargin ?? 0) + (estimatedFee ?? 0);
      if (!perpetualAccount.account || required > perpetualAccount.account.availableBalance) return '可用保证金不足';
    } else if (!activePosition || quantityNumber > closeableQuantity) {
      return `可平数量不足，当前可平 ${closeableQuantity.toLocaleString()}`;
    }
    return null;
  }, [action, activePosition, closeableQuantity, contract, estimatedFee, estimatedMargin, leverage, orderType, perpetualAccount.account, price, priceDigits, quantity, quantityDigits, quantityNumber]);

  const refreshContracts = useCallback(async () => {
    const nextContracts = await fetchPerpetualContracts();
    setContracts(nextContracts);
    const activeContract = nextContracts.find((item) => item.symbol === `${activeSymbolRef.current}-SWAP`);
    if (activeContract && !priceTouchedRef.current) {
      const nextPrice = isBuyOrder ? activeContract.bestAsk : activeContract.bestBid;
      if (nextPrice != null) setPrice(inputPrice(nextPrice, activeContract.priceScale));
    }
  }, [isBuyOrder]);

  const refreshMarket = useCallback(async () => {
    const requestedSymbol = activeMarket.symbol;
    const [snapshotResult, tradesResult] = await Promise.all([
      fetchMarketSnapshot(requestedSymbol, 12),
      fetchRecentTrades(requestedSymbol, 24),
    ]);
    if (activeSymbolRef.current !== requestedSymbol) return;
    const stats = computeMarketStats(snapshotResult);
    setBook({
      asks: snapshotToRows(snapshotResult.asks, priceDigits, quantityDigits).reverse(),
      bids: snapshotToRows(snapshotResult.bids, priceDigits, quantityDigits),
    });
    setMarketStats(stats);
    setRecentTrades(tradesToRows(tradesResult, priceDigits, quantityDigits));
    setApiState('永续服务已连接 · OKX 标记价格');
  }, [activeMarket.symbol, priceDigits, quantityDigits]);

  useEffect(() => {
    void refreshContracts().catch((error) => setApiState(error instanceof Error ? error.message : '合约行情同步失败'));
    const timer = window.setInterval(() => void refreshContracts().catch(() => undefined), CONTRACT_POLL_MS);
    return () => window.clearInterval(timer);
  }, [refreshContracts]);

  useEffect(() => {
    void refreshMarket().catch((error) => setApiState(error instanceof Error ? error.message : '订单簿同步失败'));
    const timer = window.setInterval(() => void refreshMarket().catch(() => undefined), MARKET_POLL_MS);
    return () => window.clearInterval(timer);
  }, [refreshMarket]);

  const switchMarket = (market: TradeMarket) => {
    if (market.symbol === activeMarket.symbol) {
      setMarketMenuOpen(false);
      return;
    }
    activeSymbolRef.current = market.symbol;
    priceTouchedRef.current = false;
    setActiveMarket(market);
    setMarketMenuOpen(false);
    setBook({ asks: [], bids: [] });
    setMarketStats(null);
    setRecentTrades([]);
    setPrice('');
    setQuantity(market.defaultQuantity);
    setApiState(`正在切换至 ${market.compactSymbol} 永续...`);
  };

  const handleDirectionChange = (nextDirection: 'LONG' | 'SHORT') => {
    setDirection(nextDirection);
    priceTouchedRef.current = false;
    const nextIsBuy = (action === 'OPEN' && nextDirection === 'LONG') || (action === 'CLOSE' && nextDirection === 'SHORT');
    const nextPrice = nextIsBuy ? contract?.bestAsk : contract?.bestBid;
    if (nextPrice != null) setPrice(inputPrice(nextPrice, priceDigits));
  };

  const handleActionChange = (nextAction: 'OPEN' | 'CLOSE') => {
    setAction(nextAction);
    priceTouchedRef.current = false;
    const nextIsBuy = (nextAction === 'OPEN' && direction === 'LONG') || (nextAction === 'CLOSE' && direction === 'SHORT');
    const nextPrice = nextIsBuy ? contract?.bestAsk : contract?.bestBid;
    if (nextPrice != null) setPrice(inputPrice(nextPrice, priceDigits));
  };

  const handleOrderTypeChange = (nextType: 'LIMIT' | 'MARKET') => {
    setOrderType(nextType);
    if (nextType === 'LIMIT') {
      priceTouchedRef.current = false;
      if (defaultOrderPrice != null) setPrice(inputPrice(defaultOrderPrice, priceDigits));
    }
  };

  const handlePercentChange = (percent: number) => {
    if (percent === 0) {
      setQuantity('');
      return;
    }
    if (action === 'CLOSE') {
      setQuantity(floorToDigits(closeableQuantity * percent / 100, quantityDigits));
      return;
    }
    if (!perpetualAccount.account || !effectivePrice) return;
    const feeMultiplier = 1 / leverage + (contract?.takerFeeRate ?? 0);
    const nextQuantity = perpetualAccount.account.availableBalance * percent / 100 / effectivePrice / feeMultiplier;
    setQuantity(floorToDigits(nextQuantity, quantityDigits));
  };

  const handleSubmit = async () => {
    if (submitting) return;
    if (!loggedIn || !accessToken()) {
      signInWithSupabase();
      return;
    }
    if (validationError || !contract || quantityNumber == null) {
      setApiState(validationError ?? '请检查合约订单');
      return;
    }
    setSubmitting(true);
    try {
      const side = action === 'OPEN'
        ? (direction === 'LONG' ? 'BUY' : 'SELL')
        : (direction === 'LONG' ? 'SELL' : 'BUY');
      const result = await submitPerpetualOrder({
        symbol: contract.symbol,
        side,
        positionAction: action,
        type: orderType,
        timeInForce: orderType === 'LIMIT' ? 'GTC' : 'IOC',
        ...(orderType === 'LIMIT' ? { price: Number(price) } : {}),
        quantity: quantityNumber,
        leverage,
      });
      setApiState(`合约订单 #${result.orderId} · ${result.status}`);
      await Promise.all([perpetualAccount.refresh(true), refreshContracts(), refreshMarket()]);
    } catch (error) {
      setApiState(`下单失败：${error instanceof Error ? error.message : '未知错误'}`);
    } finally {
      setSubmitting(false);
    }
  };

  const fundingSeconds = 8 * 60 * 60 - Math.floor(Date.now() / 1000) % (8 * 60 * 60);
  const fundingCountdown = [Math.floor(fundingSeconds / 3600), Math.floor(fundingSeconds % 3600 / 60), fundingSeconds % 60]
    .map((value) => value.toString().padStart(2, '0')).join(':');
  const displayPrice = formatPrice(markPrice, priceDigits);

  return (
    <GateShell activeNav="futures">
      <div className="bmtrade-page bmtrade-futures-page">
        <section className="bmtrade-market-strip" aria-label="永续快捷行情">
          {PERPETUAL_MARKETS.map((market) => {
            const item = contracts.find((contractItem) => contractItem.symbol === `${market.symbol}-SWAP`);
            return <button key={market.symbol} className={market.symbol === activeMarket.symbol ? 'active' : undefined} onClick={() => switchMarket(market)}>{market.compactSymbol} <span className={item?.markPrice != null ? 'up' : undefined}>{formatPrice(item?.markPrice, item?.priceScale ?? market.priceDigits)}</span></button>;
          })}
        </section>

        <section className="bmtrade-instrument-bar">
          <div className="bmtrade-symbol-picker">
            <button onClick={() => setMarketMenuOpen((open) => !open)} aria-expanded={marketMenuOpen}>
              <img src={activeMarket.logo} alt={activeMarket.base} />
              <span><strong>{activeMarket.compactSymbol} <ArrowLeftRight size={15} /></strong><small>USDT 永续</small></span><ChevronDown size={14} />
            </button>
            {marketMenuOpen && <div className="bmtrade-symbol-menu"><strong>永续合约</strong>{PERPETUAL_MARKETS.map((market) => { const item = contracts.find((contractItem) => contractItem.symbol === `${market.symbol}-SWAP`); return <button key={market.symbol} className={market.symbol === activeMarket.symbol ? 'active' : undefined} onClick={() => switchMarket(market)}><img src={market.logo} alt="" /><span>{market.base}/USDT<small>逐仓 · 最高 {item?.maxLeverage ?? '--'}x</small></span><em>{formatPrice(item?.markPrice, item?.priceScale ?? market.priceDigits)}</em></button>; })}</div>}
          </div>
          <div className="bmtrade-live-price"><strong>{displayPrice}</strong><span className="up">标记</span></div>
          <div className="bmtrade-instrument-stats">
            <div><span>标记价格</span><strong>{displayPrice}</strong></div><div><span>指数价格</span><strong>{formatPrice(marketStats?.midPrice, priceDigits)}</strong></div><div><span>最优买价</span><strong>{formatPrice(contract?.bestBid, priceDigits)}</strong></div><div><span>最优卖价</span><strong>{formatPrice(contract?.bestAsk, priceDigits)}</strong></div><div><span>最高杠杆</span><strong>{contract?.maxLeverage ?? '--'}x</strong></div><div><span>维持保证金率</span><strong>{contract ? `${(contract.maintenanceMarginRate * 100).toFixed(2)}%` : '--'}</strong></div><div className="bmtrade-funding-stat"><span>资金费率 / 倒计时</span><strong>{contract ? `${contract.fundingRate >= 0 ? '+' : ''}${(contract.fundingRate * 100).toFixed(4)}%` : '--'} / {fundingCountdown}</strong></div>
          </div>
        </section>

        <div className="bmtrade-workspace-grid">
          <section className="bmtrade-panel bmtrade-chart-panel">
            <div className="bmtrade-chart-tabs" role="tablist" aria-label="永续图表视图">{CHART_TABS.map((tab) => <button key={tab} role="tab" aria-selected={chartTab === tab} className={chartTab === tab ? 'active' : undefined} onClick={() => setChartTab(tab)}>{tab}</button>)}</div>
            {chartTab === 'K线' && <><div className="bmtrade-chart-toolbar">{TRADE_TIMEFRAMES.map((item) => <button key={item} className={timeframe === item ? 'active' : undefined} onClick={() => setTimeframe(item)}>{item}</button>)}<i /><button className="icon" aria-label="撤销"><Undo2 size={14} /></button><button className="icon" aria-label="重做"><Redo2 size={14} /></button><button className="icon" aria-label="行情指标"><BarChart3 size={15} /></button><button className="icon" aria-label="K线设置"><Settings size={14} /></button><button className="icon" aria-label="绘图"><Pencil size={14} /></button><div className="bmtrade-chart-toolbar-end"><button>标记价格 <ChevronDown size={12} /></button><button className="icon" aria-label="图表截图"><Camera size={15} /></button><button className="icon" aria-label="全屏"><Maximize2 size={15} /></button></div></div><TradingViewChart currentPrice={markPrice} priceDigits={priceDigits} symbol={`${activeMarket.compactSymbol}.P`} timeframe={timeframe} /></>}
            {chartTab === '信息' && <div className="bmtrade-chart-info"><h3>{activeMarket.base} / USDT 永续</h3><p>USDT 本位逐仓永续合约，使用 OKX 公共永续 ticker 作为标记价格。所有订单、保证金和盈亏均为测试环境模拟数据。</p><dl><div><dt>保证金模式</dt><dd>逐仓</dd></div><div><dt>价格精度</dt><dd>{priceDigits} 位</dd></div><div><dt>数量精度</dt><dd>{quantityDigits} 位</dd></div></dl></div>}
            {chartTab === '深度' && <MarketDepthChart asks={book.asks} baseAsset={activeMarket.base} bids={book.bids} midPrice={markPrice} priceDigits={priceDigits} quoteAsset="USDT" />}
            {chartTab === '交易数据' && <div className="bmtrade-history-table chart-data"><div><span>方向</span><span>价格</span><span>数量</span><span>时间</span></div>{recentTrades.slice(0, 12).map((trade) => <div key={trade.tradeId}><span className={trade.side === 'buy' ? 'up' : 'down'}>{trade.side === 'buy' ? '买入' : '卖出'}</span><span>{trade.price}</span><span>{trade.amount}</span><span>{trade.time}</span></div>)}</div>}
          </section>

          <OrderBookPanel asks={book.asks} baseAsset={activeMarket.base} bids={book.bids} loading={markPrice == null} midPrice={displayPrice} marketMakerStatus={null} priceTick={(10 ** -priceDigits).toFixed(priceDigits)} quoteAsset="USDT" recentTrades={recentTrades} />
          <PerpetualTicket account={perpetualAccount.account} action={action} apiState={apiState} canTrade={loggedIn} contract={contract} direction={direction} estimatedFee={estimatedFee} estimatedMargin={estimatedMargin} leverage={leverage} orderType={orderType} price={price} quantity={quantity} submitting={submitting} validationError={validationError} validOrder={validationError == null} onActionChange={handleActionChange} onDirectionChange={handleDirectionChange} onLeverageChange={setLeverage} onOrderTypeChange={handleOrderTypeChange} onPercentChange={handlePercentChange} onPriceChange={(value) => { priceTouchedRef.current = true; setPrice(value); }} onQuantityChange={setQuantity} onSubmit={handleSubmit} />
          <PerpetualLowerPanel account={perpetualAccount.account} error={perpetualAccount.error} fills={perpetualAccount.fills} ledger={perpetualAccount.ledger} loading={perpetualAccount.loading} loggedIn={loggedIn} orders={perpetualAccount.orders} positionHistory={perpetualAccount.positionHistory} onRefresh={perpetualAccount.refresh} />
          <aside className="bmtrade-panel bmtrade-account-summary"><strong>合约账户</strong><div><span>钱包余额</span><b>{perpetualAccount.account ? `${formatPrice(perpetualAccount.account.walletBalance, 2)} USDT` : '--'}</b></div><div><span>账户权益</span><b className={(perpetualAccount.account?.unrealizedPnl ?? 0) >= 0 ? 'up' : 'down'}>{perpetualAccount.account ? `${formatPrice(perpetualAccount.account.equity, 2)} USDT` : '--'}</b></div><div><span>可用保证金</span><b>{perpetualAccount.account ? `${formatPrice(perpetualAccount.account.availableBalance, 2)} USDT` : '--'}</b></div><div><span>未实现盈亏</span><b className={(perpetualAccount.account?.unrealizedPnl ?? 0) >= 0 ? 'up' : 'down'}>{perpetualAccount.account ? `${perpetualAccount.account.unrealizedPnl >= 0 ? '+' : ''}${formatPrice(perpetualAccount.account.unrealizedPnl, 2)} USDT` : '--'}</b></div><small>模拟永续账户与现货资产隔离</small></aside>
        </div>

        <footer className="bmtrade-status-bar"><span className="online"><Wifi size={13} /> 永续风控在线</span><i />{PERPETUAL_MARKETS.map((market) => { const item = contracts.find((contractItem) => contractItem.symbol === `${market.symbol}-SWAP`); return <button key={market.symbol} onClick={() => switchMarket(market)}>{market.compactSymbol}<b className="up">永续</b><em>{formatPrice(item?.markPrice, item?.priceScale ?? market.priceDigits)}</em></button>; })}<span className="bmtrade-status-end"><Star size={12} /> 模拟合约教学环境</span></footer>
      </div>
    </GateShell>
  );
}

function positiveNumber(value: string) {
  const parsed = Number(value);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
}

function decimalPlaces(value: string) {
  const fraction = value.split('.')[1];
  return fraction ? fraction.length : 0;
}

function floorToDigits(value: number, digits: number) {
  const factor = 10 ** digits;
  return (Math.floor(Math.max(0, value) * factor) / factor).toFixed(digits);
}

function inputPrice(value: number, digits: number) {
  return value.toFixed(digits);
}
