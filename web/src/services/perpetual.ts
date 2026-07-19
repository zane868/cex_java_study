import { accessToken } from './auth';

export type PerpetualContract = {
  symbol: string;
  underlyingAsset: string;
  quoteAsset: string;
  priceScale: number;
  quantityScale: number;
  maxLeverage: number;
  maintenanceMarginRate: number;
  takerFeeRate: number;
  fundingRate: number;
  status: 'ACTIVE' | 'SUSPENDED';
  markPrice: number | null;
  bestBid: number | null;
  bestAsk: number | null;
  exchangeTimestamp: string | null;
  priceSource: string | null;
  error: string | null;
};

export type PerpetualPosition = {
  positionId: number;
  symbol: string;
  side: 'LONG' | 'SHORT';
  quantity: number;
  frozenQuantity: number;
  averageEntryPrice: number;
  markPrice: number;
  isolatedMargin: number;
  leverage: number;
  unrealizedPnl: number;
  realizedPnl: number;
  liquidationPrice: number;
  updatedAt: string;
};

export type PerpetualAccount = {
  walletBalance: number;
  availableBalance: number;
  lockedMargin: number;
  isolatedMargin: number;
  unrealizedPnl: number;
  equity: number;
  positions: PerpetualPosition[];
};

export type PerpetualOrder = {
  orderId: number;
  clientOrderId: string;
  symbol: string;
  side: 'BUY' | 'SELL';
  positionAction: 'OPEN' | 'CLOSE';
  positionSide: 'LONG' | 'SHORT';
  type: 'LIMIT' | 'MARKET';
  timeInForce: 'GTC' | 'IOC';
  price: number | null;
  quantity: number;
  filledQuantity: number;
  averageFillPrice: number | null;
  leverage: number;
  source: 'USER' | 'LIQUIDATION';
  status: 'OPEN' | 'FILLED' | 'CANCELED' | 'REJECTED';
  rejectReason: string | null;
  createdAt: string;
  updatedAt: string;
};

export type PerpetualFill = {
  fillId: number;
  orderId: number;
  symbol: string;
  positionSide: 'LONG' | 'SHORT';
  executionPrice: number;
  quantity: number;
  fee: number;
  realizedPnl: number;
  liquidityRole: 'MAKER' | 'TAKER';
  createdAt: string;
};

export type PerpetualPositionHistory = {
  positionId: number;
  symbol: string;
  side: 'LONG' | 'SHORT';
  averageEntryPrice: number;
  averageExitPrice: number | null;
  closedQuantity: number;
  realizedPnl: number;
  leverage: number;
  status: 'CLOSED' | 'LIQUIDATED';
  openedAt: string;
  closedAt: string | null;
};

export type PerpetualLedgerEntry = {
  entryId: number;
  entryType: 'DEMO_CREDIT' | 'TRADING_FEE' | 'TRADE_SETTLEMENT' | 'FUNDING_FEE' | 'LIQUIDATION';
  amount: number;
  walletBalanceAfter: number;
  referenceType: string;
  referenceId: string;
  createdAt: string;
};

export type SubmitPerpetualOrder = {
  clientOrderId?: string;
  symbol: string;
  side: 'BUY' | 'SELL';
  positionAction: 'OPEN' | 'CLOSE';
  type: 'LIMIT' | 'MARKET';
  timeInForce?: 'GTC' | 'IOC';
  price?: number;
  quantity: number;
  leverage: number;
};

const API_BASE = '';

async function authenticatedRequest(url: string, init?: RequestInit) {
  const token = accessToken();
  if (!token) throw new Error('登录状态已失效，请重新登录');
  const headers = new Headers(init?.headers);
  headers.set('Authorization', `Bearer ${token}`);
  if (init?.body) headers.set('Content-Type', 'application/json');
  const response = await fetch(url, { ...init, headers });
  if (!response.ok) throw await responseError(response);
  return response;
}

async function responseError(response: Response) {
  const body = await response.text();
  try {
    const parsed = JSON.parse(body) as { message?: string };
    return new Error(parsed.message ?? `请求失败：${response.status}`);
  } catch {
    return new Error(body || `请求失败：${response.status}`);
  }
}

export async function fetchPerpetualContracts(): Promise<PerpetualContract[]> {
  const response = await fetch(`${API_BASE}/api/perpetual/contracts`);
  if (!response.ok) throw await responseError(response);
  return response.json();
}

export async function fetchPerpetualTicker(symbol: string): Promise<PerpetualContract> {
  const response = await fetch(`${API_BASE}/api/perpetual/ticker?symbol=${encodeURIComponent(symbol)}`);
  if (!response.ok) throw await responseError(response);
  return response.json();
}

export async function fetchPerpetualAccount(): Promise<PerpetualAccount> {
  const response = await authenticatedRequest(`${API_BASE}/api/perpetual/account`);
  return response.json();
}

export async function fetchPerpetualOrders(state: 'ALL' | 'OPEN' | 'HISTORY' = 'ALL'): Promise<PerpetualOrder[]> {
  const response = await authenticatedRequest(`${API_BASE}/api/perpetual/orders?state=${state}&limit=200`);
  return response.json();
}

export async function fetchPerpetualFills(): Promise<PerpetualFill[]> {
  const response = await authenticatedRequest(`${API_BASE}/api/perpetual/fills?limit=200`);
  return response.json();
}

export async function fetchPerpetualPositionHistory(): Promise<PerpetualPositionHistory[]> {
  const response = await authenticatedRequest(`${API_BASE}/api/perpetual/positions/history?limit=200`);
  return response.json();
}

export async function fetchPerpetualLedger(): Promise<PerpetualLedgerEntry[]> {
  const response = await authenticatedRequest(`${API_BASE}/api/perpetual/ledger?limit=200`);
  return response.json();
}

export async function submitPerpetualOrder(input: SubmitPerpetualOrder): Promise<PerpetualOrder> {
  const response = await authenticatedRequest(`${API_BASE}/api/perpetual/orders`, {
    method: 'POST',
    body: JSON.stringify(input),
  });
  return response.json();
}

export async function cancelPerpetualOrder(orderId: number): Promise<PerpetualOrder> {
  const response = await authenticatedRequest(`${API_BASE}/api/perpetual/orders/${orderId}/cancel`, {
    method: 'POST',
  });
  return response.json();
}
