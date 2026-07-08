import { accessToken } from './auth';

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

export async function fetchDeposits(): Promise<ChainDeposit[]> {
  const response = await fetch(`${API_BASE}/api/assets/deposits`, {
    headers: authHeaders(),
  });
  if (!response.ok) {
    throw new Error(`deposit request failed: ${response.status}`);
  }
  return response.json();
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
  { asset: 'TRX', chain: 'TRON', network: 'NILE', label: 'TRX · Tron Nile' },
];
