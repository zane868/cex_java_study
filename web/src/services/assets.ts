import { accessToken } from './auth';
import { computeMarketStats, fetchMarketSnapshot } from './market';

const API_BASE = '';

export type WalletAsset = {
  asset: string;
  chain: string;
  network: string;
  available: string;
  frozen: string;
  address: string;
  label: string;
};

export type WalletOverview = {
  userId: number;
  assets: WalletAsset[];
  chainWallets: ChainWallet[];
  volume30dUsd: string;
};

export type ChainWallet = {
  chain: string;
  network: string;
  address: string;
  walletScheme: string;
};

export type ChainDeposit = {
  id: number;
  txHash: string;
  asset: string;
  chain: string;
  network: string;
  depositAddress: string;
  amount: string;
  confirmations: number;
  requiredConfirmations: number;
  status: string;
  detectedAt: string;
  confirmedAt: string | null;
  creditedAt: string | null;
};

export type SimulateDepositInput = {
  asset: string;
  chain: string;
  network: string;
  txHash: string;
  amount: string;
  confirmations: number;
};

export const DEFAULT_ASSET_USD_PRICES: Record<string, number> = {
  BTC: 64072,
  ETH: 1840.96,
  LINK: 8.264,
  SOL: 74.98,
  TRX: 0.32365,
  USDC: 1,
  USDT: 1,
};

function authHeaders() {
  const token = accessToken();
  return {
    'Content-Type': 'application/json',
    ...(token ? { Authorization: `Bearer ${token}` } : {}),
  };
}

export async function fetchWalletOverview(): Promise<WalletOverview> {
  const response = await fetch(`${API_BASE}/api/assets/wallets`, {
    headers: authHeaders(),
  });
  if (!response.ok) {
    throw new Error(`wallet request failed: ${response.status}`);
  }
  return response.json();
}

export async function bootstrapWallets(): Promise<WalletOverview> {
  const response = await fetch(`${API_BASE}/api/assets/wallets/bootstrap`, {
    method: 'POST',
    headers: authHeaders(),
  });
  if (!response.ok) {
    throw new Error(`wallet bootstrap failed: ${response.status}`);
  }
  return response.json();
}

export async function fetchDeposits(): Promise<ChainDeposit[]> {
  const response = await fetch(`${API_BASE}/api/assets/deposits`, {
    headers: authHeaders(),
  });
  if (!response.ok) {
    throw new Error(`deposit request failed: ${response.status}`);
  }
  return response.json();
}

export async function fetchAssetUsdPrices(assets: string[]): Promise<Record<string, number>> {
  const uniqueAssets = [...new Set(assets.map((asset) => asset.toUpperCase()))];
  const prices = { ...DEFAULT_ASSET_USD_PRICES };
  const marketAssets = uniqueAssets.filter((asset) => asset !== 'USDT');
  const snapshots = await Promise.allSettled(
    marketAssets.map((asset) => fetchMarketSnapshot(`${asset}-USDT`, 1)),
  );
  snapshots.forEach((result, index) => {
    if (result.status !== 'fulfilled') {
      return;
    }
    const midPrice = computeMarketStats(result.value).midPrice;
    if (midPrice != null && Number.isFinite(midPrice) && midPrice > 0) {
      prices[marketAssets[index]] = midPrice;
    }
  });
  return prices;
}

export function walletUsdValue(assets: WalletAsset[], prices: Record<string, number>) {
  return assets.reduce((sum, asset) => {
    const balance = Number(asset.available) + Number(asset.frozen);
    return sum + (Number.isFinite(balance) ? balance : 0) * (prices[asset.asset] ?? 0);
  }, 0);
}

export async function fetchWalletValuation() {
  const wallet = await fetchWalletOverview();
  const prices = await fetchAssetUsdPrices(wallet.assets.map((asset) => asset.asset));
  return {
    totalUsd: walletUsdValue(wallet.assets, prices),
    wallet,
  };
}

export async function simulateDeposit(input: SimulateDepositInput): Promise<ChainDeposit> {
  const response = await fetch(`${API_BASE}/api/assets/deposits/simulate`, {
    method: 'POST',
    headers: authHeaders(),
    body: JSON.stringify(input),
  });
  if (!response.ok) {
    const text = await response.text();
    throw new Error(text || `simulate deposit failed: ${response.status}`);
  }
  return response.json();
}

export const depositNetworks = [
  { asset: 'ETH', chain: 'EVM', network: 'SEPOLIA', label: 'ETH · Sepolia' },
  { asset: 'ETH', chain: 'EVM', network: 'BASE_SEPOLIA', label: 'ETH · Base Sepolia' },
  { asset: 'USDT', chain: 'EVM', network: 'SEPOLIA', label: 'USDT · Sepolia' },
  { asset: 'USDT', chain: 'EVM', network: 'BASE_SEPOLIA', label: 'USDT · Base Sepolia' },
  { asset: 'SOL', chain: 'SOLANA', network: 'DEVNET', label: 'SOL · Solana Devnet' },
  { asset: 'USDT', chain: 'SOLANA', network: 'DEVNET', label: 'USDT · Solana Devnet' },
  { asset: 'TRX', chain: 'TRON', network: 'NILE', label: 'TRX · Tron Nile' },
  { asset: 'USDT', chain: 'TRON', network: 'NILE', label: 'USDT · Tron Nile' },
];
