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
  };
  internalTrades: number;
  externalExecutions: number;
};

export type RecentTrade = {
  price: string;
  amount: string;
  time: string;
  side: 'buy' | 'sell';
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

export type OpenOrder = {
  symbol: string;
  side: '买入' | '卖出';
  price: string;
  amount: string;
  filled: string;
  status: string;
};

export const API_BASE = '';
export const ACTIVE_SYMBOL = 'ETH-USDT';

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

export async function submitOrder(input: SubmitOrderInput): Promise<SubmitOrderResponse> {
  const response = await fetch(`${API_BASE}/api/orders`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      ...(accessToken() ? { Authorization: `Bearer ${accessToken()}` } : {}),
    },
    body: JSON.stringify(input),
  });
  if (!response.ok) {
    const text = await response.text();
    throw new Error(text || `submit order failed: ${response.status}`);
  }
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

export function snapshotToRows(levels: MarketSnapshot['bids'] | MarketSnapshot['asks']): BookRow[] {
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
      price: formatPrice(rawPrice, 8),
      amount: rawAmount.toLocaleString(undefined, { maximumFractionDigits: 8 }),
      total: formatPrice(rawPrice * rawAmount, 2),
      depth: Math.max(8, Math.round((rawAmount / max) * 100)),
    };
  });
}

export function tradesToRows(trades: MarketTrade[]): RecentTrade[] {
  return trades.map((trade) => ({
    price: formatPrice(Number(trade.price), 8),
    amount: Number(trade.quantity).toLocaleString(undefined, { maximumFractionDigits: 8 }),
    time: new Date(trade.tradedAt).toLocaleTimeString('zh-CN', { hour12: false }),
    side: trade.side === 'BUY' ? 'buy' : 'sell',
  }));
}

export const pairCatalog: Pair[] = [
  { symbol: 'ETH-USDT', base: 'ETH', quote: 'USDT', price: '--', change: '--', volume: '--', liquidity: 'Sepolia' },
  { symbol: 'SOL-USDT', base: 'SOL', quote: 'USDT', price: '--', change: '未接入', volume: '--', liquidity: 'Solana Devnet' },
  { symbol: 'TRX-USDT', base: 'TRX', quote: 'USDT', price: '--', change: '未接入', volume: '--', liquidity: 'Tron Nile' },
  { symbol: 'USDT-USDC', base: 'USDT', quote: 'USDC', price: '--', change: '未接入', volume: '--', liquidity: 'Sepolia' },
  { symbol: 'LINK-USDT', base: 'LINK', quote: 'USDT', price: '--', change: '未接入', volume: '--', liquidity: 'Sepolia' },
  { symbol: 'USDT-TRX', base: 'USDT', quote: 'TRX', price: '--', change: '未接入', volume: '--', liquidity: 'Tron Nile' },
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

export const openOrders: OpenOrder[] = [
  { symbol: 'ETH-USDT', side: '买入', price: '3,410.00', amount: '2.0000', filled: '0.0000', status: '挂单中' },
  { symbol: 'ETH-USDT', side: '卖出', price: '3,480.00', amount: '0.5000', filled: '0.1200', status: '部分成交' },
  { symbol: 'USDT-USDC', side: '买入', price: '0.9998', amount: '2,000.00', filled: '0.00', status: '等待撮合' },
];
