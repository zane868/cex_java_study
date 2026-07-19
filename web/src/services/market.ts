import { accessToken } from './auth';

export type Pair = {
  symbol: string;
  price: string;
  change: string;
  volume: string;
  base: string;
  quote: string;
  liquidity: string;
};

export type TradeMarket = {
  symbol: string;
  compactSymbol: string;
  base: string;
  quote: string;
  logo: string;
  priceDigits: number;
  quantityDigits: number;
  availableBase: number;
  defaultQuantity: string;
};

export type BookRow = {
  price: string;
  amount: string;
  total: string;
  depth: number;
  rawPrice: number;
  rawAmount: number;
};

export type MarketSnapshot = {
  symbol: string;
  bids: Array<{ price: string; quantity: string }>;
  asks: Array<{ price: string; quantity: string }>;
};

export type MarketTrade = {
  tradeId: number;
  symbol: string;
  side: 'BUY' | 'SELL';
  price: string;
  quantity: string;
  tradedAt: string;
};

export type MarketStats = {
  symbol: string;
  bestBid: number | null;
  bestAsk: number | null;
  lastPrice: number | null;
  midPrice: number | null;
  spread: number | null;
};

export type PublicMarketTicker = {
  symbol: string;
  lastPrice: number;
  open24h: number;
  high24h: number;
  low24h: number;
  volumeBase: number;
  volumeQuote: number;
  changePercent: number;
  exchangeTimestamp: string;
  source: 'OKX_PUBLIC_SPOT_TICKER';
};

export type SubmitOrderInput = {
  userId?: string;
  symbol: string;
  side: 'BUY' | 'SELL';
  type: 'LIMIT' | 'MARKET';
  price?: string;
  quantity: string;
  allowExternalLiquidity?: boolean;
};

export type SubmitOrderResponse = {
  order: {
    orderId: number;
    symbol: string;
    side: 'BUY' | 'SELL';
    type: 'LIMIT' | 'MARKET';
    price: string | null;
    quantity: string;
    filledQuantity: string;
    remainingQuantity: string;
    status: string;
    createdAt: string;
  };
  internalTrades: number;
  externalExecutions: number;
};

export type UserOrder = SubmitOrderResponse['order'] & {
  clientOrderId: string;
  userId: string;
};

export type UserOrderFilters = {
  limit?: number;
  side?: 'BUY' | 'SELL';
  state?: 'ALL' | 'OPEN' | 'HISTORY';
  symbol?: string;
  type?: 'LIMIT' | 'MARKET';
};

export type RecentTrade = {
  tradeId: number;
  price: string;
  amount: string;
  time: string;
  side: 'buy' | 'sell';
};

export type DemoMarketMakerStatus = {
  enabled: boolean;
  running: boolean;
  symbol: string;
  source: string;
  referenceInstrument: string;
  referencePrice: string | null;
  lastQuoteAt: string | null;
  lastRefreshAt: string | null;
  lastError: string | null;
  depthLevels: number;
  restingOrders: number;
  cycle: number;
};

export type SpotPosition = {
  asset: string;
  chain: string;
  network: string;
  available: string;
  frozen: string;
  updatedAt: string;
};

export type ActivityOrder = {
  clientOrderId: string;
  symbol: string;
  side: 'BUY' | 'SELL';
  lockedAsset: string;
  reservedAmount: string;
  remainingAmount: string;
  filledQuantity: string;
  filledQuote: string;
  status: 'OPEN' | 'FILLED' | 'RELEASED';
  createdAt: string;
  updatedAt: string;
};

export type SettlementTrade = {
  settlementKey: string;
  clientOrderId: string;
  symbol: string;
  side: 'BUY' | 'SELL';
  liquidityRole: 'MAKER' | 'TAKER';
  price: string;
  quantity: string;
  baseDelta: string;
  quoteDelta: string;
  createdAt: string;
};

export type FundFlow = {
  type: 'DEPOSIT' | 'TRADE_BASE' | 'TRADE_QUOTE';
  asset: string;
  amount: string;
  reference: string;
  status: string;
  createdAt: string;
};

export type TradingActivity = {
  positions: SpotPosition[];
  orders: ActivityOrder[];
  trades: SettlementTrade[];
  fundFlows: FundFlow[];
};

export type AssetRow = {
  asset: string;
  chain: string;
  available: string;
  frozen: string;
  address: string;
  value: string;
  status: string;
};

export type WalletStep = {
  label: string;
  value: string;
  state: 'done' | 'active' | 'idle';
};

export const API_BASE = '';
export const DEFAULT_TRADE_SYMBOL = 'ETH-USDT';
export const ACTIVE_SYMBOL = DEFAULT_TRADE_SYMBOL;

export const tradeMarkets: TradeMarket[] = [
  { symbol: 'ETH-USDT', compactSymbol: 'ETHUSDT', base: 'ETH', quote: 'USDT', logo: '/coins/eth.png', priceDigits: 2, quantityDigits: 4, availableBase: 8.32, defaultQuantity: '1.25' },
  { symbol: 'BTC-USDT', compactSymbol: 'BTCUSDT', base: 'BTC', quote: 'USDT', logo: '/coins/btc.png', priceDigits: 2, quantityDigits: 6, availableBase: 0.42, defaultQuantity: '0.02' },
  { symbol: 'SOL-USDT', compactSymbol: 'SOLUSDT', base: 'SOL', quote: 'USDT', logo: '/coins/sol.png', priceDigits: 2, quantityDigits: 4, availableBase: 126.45, defaultQuantity: '10' },
  { symbol: 'TRX-USDT', compactSymbol: 'TRXUSDT', base: 'TRX', quote: 'USDT', logo: '/coins/trx.png', priceDigits: 5, quantityDigits: 2, availableBase: 84200, defaultQuantity: '1000' },
  { symbol: 'LINK-USDT', compactSymbol: 'LINKUSDT', base: 'LINK', quote: 'USDT', logo: '/coins/link.svg', priceDigits: 4, quantityDigits: 3, availableBase: 320, defaultQuantity: '25' },
  { symbol: 'USDC-USDT', compactSymbol: 'USDCUSDT', base: 'USDC', quote: 'USDT', logo: '/coins/usdc.svg', priceDigits: 4, quantityDigits: 2, availableBase: 4260, defaultQuantity: '500' },
];

export async function fetchMarketSnapshot(symbol = 'ETH-USDT', depth = 10): Promise<MarketSnapshot> {
  const response = await fetch(`${API_BASE}/api/market/snapshot?symbol=${encodeURIComponent(symbol)}&depth=${depth}`);
  if (!response.ok) {
    throw new Error(`snapshot request failed: ${response.status}`);
  }
  return response.json();
}

export async function fetchRecentTrades(symbol = 'ETH-USDT', limit = 20): Promise<MarketTrade[]> {
  const response = await fetch(`${API_BASE}/api/market/trades?symbol=${encodeURIComponent(symbol)}&limit=${limit}`);
  if (!response.ok) {
    throw new Error(`trades request failed: ${response.status}`);
  }
  return response.json();
}

export async function fetchDemoMarketMakerStatus(symbol = DEFAULT_TRADE_SYMBOL): Promise<DemoMarketMakerStatus> {
  const response = await fetch(`${API_BASE}/api/market/demo-market-maker?symbol=${encodeURIComponent(symbol)}`);
  if (!response.ok) {
    throw new Error(`market maker status request failed: ${response.status}`);
  }
  return response.json();
}

export async function fetchDemoMarketMakerStatuses(): Promise<DemoMarketMakerStatus[]> {
  const response = await fetch(`${API_BASE}/api/market/demo-market-makers`);
  if (!response.ok) {
    throw new Error(`market maker statuses request failed: ${response.status}`);
  }
  return response.json();
}

export async function fetchPublicMarketTickers(
  symbols: string[],
  signal?: AbortSignal,
): Promise<PublicMarketTicker[]> {
  const response = await fetch(
    `${API_BASE}/api/market/tickers?symbols=${encodeURIComponent(symbols.join(','))}`,
    { signal },
  );
  if (!response.ok) {
    throw new Error(`public market tickers request failed: ${response.status}`);
  }
  return response.json();
}

export async function submitOrder(input: SubmitOrderInput): Promise<SubmitOrderResponse> {
  const token = accessToken();
  const response = await fetch(`${API_BASE}/api/orders`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: JSON.stringify(input),
  });
  if (!response.ok) {
    const text = await response.text();
    let message = text;
    try {
      const error = JSON.parse(text) as { message?: string };
      message = error.message ?? text;
    } catch {
      // Non-JSON responses (for example a proxy error) are still useful to surface verbatim.
    }
    throw new Error(message || `submit order failed: ${response.status}`);
  }
  return response.json();
}

async function authenticatedRequest(url: string, init?: RequestInit) {
  const token = accessToken();
  if (!token) {
    throw new Error('登录状态已失效，请重新登录');
  }
  const headers = new Headers(init?.headers);
  if (init?.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  headers.set('Authorization', `Bearer ${token}`);
  const response = await fetch(url, {
    ...init,
    headers,
  });
  if (!response.ok) {
    const text = await response.text();
    let message = text;
    try {
      const error = JSON.parse(text) as { message?: string };
      message = error.message ?? text;
    } catch {
      // Keep a non-JSON proxy response as the fallback message.
    }
    throw new Error(message || `request failed: ${response.status}`);
  }
  return response;
}

export async function fetchUserOrders(filters: UserOrderFilters = {}): Promise<UserOrder[]> {
  const params = new URLSearchParams();
  params.set('state', filters.state ?? 'ALL');
  params.set('limit', String(filters.limit ?? 200));
  if (filters.symbol) params.set('symbol', filters.symbol);
  if (filters.side) params.set('side', filters.side);
  if (filters.type) params.set('type', filters.type);
  const response = await authenticatedRequest(`${API_BASE}/api/orders?${params.toString()}`);
  return response.json();
}

export async function fetchTradingActivity(symbol?: string, limit = 100): Promise<TradingActivity> {
  const params = new URLSearchParams({ limit: String(limit) });
  if (symbol) params.set('symbol', symbol);
  const response = await authenticatedRequest(`${API_BASE}/api/account/trading-activity?${params.toString()}`);
  return response.json();
}

export async function cancelOrderByClientId(clientOrderId: string): Promise<void> {
  await authenticatedRequest(
    `${API_BASE}/api/orders/client/${encodeURIComponent(clientOrderId)}/cancel`,
    { method: 'POST' },
  );
}

export async function cancelUserOrder(symbol: string, orderId: number): Promise<UserOrder> {
  const response = await authenticatedRequest(
    `${API_BASE}/api/orders/${orderId}/cancel?symbol=${encodeURIComponent(symbol)}`,
    { method: 'POST' },
  );
  return response.json();
}

export function formatPrice(value: number | null | undefined, maximumFractionDigits = 2) {
  if (value == null || Number.isNaN(value)) {
    return '--';
  }
  return value.toLocaleString(undefined, { maximumFractionDigits });
}

export function computeMarketStats(snapshot: MarketSnapshot): MarketStats {
  const bestBid = snapshot.bids[0] ? Number(snapshot.bids[0].price) : null;
  const bestAsk = snapshot.asks[0] ? Number(snapshot.asks[0].price) : null;
  const lastPrice = bestBid ?? bestAsk;
  const midPrice = bestBid != null && bestAsk != null ? (bestBid + bestAsk) / 2 : lastPrice;
  const spread = bestBid != null && bestAsk != null ? bestAsk - bestBid : null;
  return {
    symbol: snapshot.symbol,
    bestBid,
    bestAsk,
    lastPrice,
    midPrice,
    spread,
  };
}

export function snapshotToRows(
  levels: MarketSnapshot['bids'] | MarketSnapshot['asks'],
  priceDigits = 8,
  quantityDigits = 8,
): BookRow[] {
  if (levels.length === 0) {
    return [];
  }
  const max = Math.max(...levels.map((level) => Number(level.quantity)), 1);
  return levels.map((level) => {
    const rawPrice = Number(level.price);
    const rawAmount = Number(level.quantity);
    return {
      rawPrice,
      rawAmount,
      price: formatPrice(rawPrice, priceDigits),
      amount: rawAmount.toLocaleString(undefined, { maximumFractionDigits: quantityDigits }),
      total: formatPrice(rawPrice * rawAmount, 2),
      depth: Math.max(8, Math.round((rawAmount / max) * 100)),
    };
  });
}

export function tradesToRows(trades: MarketTrade[], priceDigits = 8, quantityDigits = 8): RecentTrade[] {
  return trades.map((trade) => ({
    tradeId: trade.tradeId,
    price: formatPrice(Number(trade.price), priceDigits),
    amount: Number(trade.quantity).toLocaleString(undefined, { maximumFractionDigits: quantityDigits }),
    time: new Date(trade.tradedAt).toLocaleTimeString('zh-CN', { hour12: false }),
    side: trade.side === 'BUY' ? 'buy' : 'sell',
  }));
}

export const pairCatalog: Pair[] = [
  { symbol: 'ETH-USDT', base: 'ETH', quote: 'USDT', price: '--', change: '--', volume: '--', liquidity: 'Sepolia' },
  { symbol: 'BTC-USDT', base: 'BTC', quote: 'USDT', price: '--', change: '--', volume: '--', liquidity: 'OKX 参考行情' },
  { symbol: 'SOL-USDT', base: 'SOL', quote: 'USDT', price: '--', change: '--', volume: '--', liquidity: 'Solana Devnet' },
  { symbol: 'TRX-USDT', base: 'TRX', quote: 'USDT', price: '--', change: '--', volume: '--', liquidity: 'Tron Nile' },
  { symbol: 'LINK-USDT', base: 'LINK', quote: 'USDT', price: '--', change: '--', volume: '--', liquidity: 'OKX 参考行情' },
  { symbol: 'USDC-USDT', base: 'USDC', quote: 'USDT', price: '--', change: '--', volume: '--', liquidity: 'OKX 参考行情' },
];

export const assets: AssetRow[] = [
  { asset: 'ETH', chain: 'Sepolia', available: '8.32000000', frozen: '0.42000000', address: '0x7A3...91e2', value: '$28,443.25', status: '已托管' },
  { asset: 'USDT', chain: 'Sepolia ERC20', available: '12,480.00', frozen: '2,500.00', address: '0x9F1...D4c8', value: '$14,980.00', status: '已托管' },
  { asset: 'SOL', chain: 'Solana Devnet', available: '126.45000000', frozen: '12.00000000', address: '7xK...sgM2', value: '$18,792.69', status: '已托管' },
  { asset: 'TRX', chain: 'Tron Nile', available: '84,200.00', frozen: '5,000.00', address: 'TXYZ...UVWX', value: '$10,758.76', status: '已托管' },
  { asset: 'USDT', chain: 'Tron Nile TRC20', available: '6,800.00', frozen: '0.00', address: 'TNile...p9a2', value: '$6,800.00', status: '已托管' },
  { asset: 'USDC', chain: 'Solana Devnet SPL', available: '4,260.00', frozen: '0.00', address: '9QeW...SPL7', value: '$4,260.00', status: '待充值' },
];

export const walletSteps: WalletStep[] = [
  { label: '生成充值地址', value: 'EVM / Solana / Tron Nile', state: 'done' },
  { label: '链上监听确认', value: 'Sepolia / Devnet / Nile', state: 'done' },
  { label: '资产入账', value: '可用余额更新', state: 'active' },
  { label: '下单冻结', value: '撮合前冻结', state: 'idle' },
];
