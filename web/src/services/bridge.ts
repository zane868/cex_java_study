import { accessToken } from './auth';

const API_BASE = '';

export type BridgeRoute = {
  routeId: number;
  asset: 'YTUSDT';
  sourceChain: string;
  sourceNetwork: string;
  destinationChain: string;
  destinationNetwork: string;
  minimumAmount: number;
  maximumAmount: number;
  fixedFee: number;
  feeRate: number;
  estimatedSeconds: number;
  status: 'PENDING' | 'ACTIVE' | 'SUSPENDED';
  protocol: 'LAYERZERO_V2_OFT';
  sourceEndpointId: number;
  destinationEndpointId: number;
};

export type ProtocolDeployment = {
  protocol: 'LAYERZERO_V2_OFT';
  asset: 'YTUSDT';
  chain: string;
  network: string;
  endpointId: number;
  contractAddress: string | null;
  programId: string | null;
  tokenMint: string | null;
  oftStore: string | null;
  explorerBaseUrl: string;
  status: 'PENDING' | 'DEPLOYED' | 'WIRED' | 'ACTIVE' | 'SUSPENDED';
  deployedTransactionHash: string | null;
  onChainAddress: string | null;
};

export type BridgeTransferStatus =
  | 'CREATED'
  | 'SOURCE_SUBMITTED'
  | 'SOURCE_CONFIRMED'
  | 'DVN_VERIFIED'
  | 'DELIVERED'
  | 'BLOCKED'
  | 'FAILED'
  | 'PROCESSING'
  | 'COMPLETED';

export type BridgeTransfer = {
  transferId: string;
  clientTransferId: string;
  asset: 'YTUSDT' | 'USDT';
  sourceChain: string;
  sourceNetwork: string;
  destinationChain: string;
  destinationNetwork: string;
  amount: number;
  feeAmount: number;
  receiveAmount: number;
  sourceBalanceAfter: number | null;
  destinationBalanceAfter: number | null;
  status: BridgeTransferStatus;
  failureReason: string | null;
  createdAt: string;
  completedAt: string | null;
  protocol: 'LAYERZERO_V2_OFT' | 'LEGACY_CUSTODIAL';
  sourceEndpointId: number | null;
  destinationEndpointId: number | null;
  sourceContractAddress: string | null;
  destinationContractAddress: string | null;
  sourceWalletAddress: string | null;
  destinationWalletAddress: string | null;
  sourceTransactionHash: string | null;
  messageGuid: string | null;
  destinationTransactionHash: string | null;
  protocolStatus: string | null;
  protocolFeeNative: number | null;
  sourceConfirmedAt: string | null;
  deliveredAt: string | null;
};

export type BridgeTransferInput = {
  clientTransferId: string;
  asset: 'YTUSDT';
  sourceChain: string;
  sourceNetwork: string;
  destinationChain: string;
  destinationNetwork: string;
  amount: number;
};

export type BridgeQuote = {
  route: BridgeRoute;
  amount: number;
  feeAmount: number;
  receiveAmount: number;
  sourceAvailable: number;
  protocolFeeNative: string;
  sourceNativeBalance: string;
  sourceWalletAddress: string;
  destinationWalletAddress: string;
};

export type FaucetClaim = {
  walletAddress: string;
  sourceTransactionHash: string;
  amount: number;
};

async function bridgeRequest(url: string, init?: RequestInit) {
  const token = accessToken();
  if (!token) {
    throw new Error('登录状态已失效，请重新登录');
  }
  const headers = new Headers(init?.headers);
  headers.set('Authorization', `Bearer ${token}`);
  if (init?.body) {
    headers.set('Content-Type', 'application/json');
  }
  const response = await fetch(`${API_BASE}${url}`, { ...init, headers });
  if (!response.ok) {
    const body = await response.text();
    let message = body || `跨链请求失败：${response.status}`;
    try {
      const parsed = JSON.parse(body) as { message?: string };
      message = parsed.message ?? message;
    } catch {
      // The API may return plain text for proxy and infrastructure errors.
    }
    throw new Error(message);
  }
  return response;
}

export async function fetchBridgeRoutes(): Promise<BridgeRoute[]> {
  const response = await bridgeRequest('/api/bridge/routes');
  return response.json();
}

export async function fetchBridgeDeployments(): Promise<ProtocolDeployment[]> {
  const response = await bridgeRequest('/api/bridge/deployments');
  return response.json();
}

export async function fetchBridgeTransfers(): Promise<BridgeTransfer[]> {
  const response = await bridgeRequest('/api/bridge/transfers?limit=50');
  return response.json();
}

export async function fetchBridgeQuote(input: BridgeTransferInput): Promise<BridgeQuote> {
  const response = await bridgeRequest('/api/bridge/quote', {
    method: 'POST',
    body: JSON.stringify(input),
  });
  return response.json();
}

export async function submitBridgeTransfer(input: BridgeTransferInput): Promise<BridgeTransfer> {
  const response = await bridgeRequest('/api/bridge/transfers', {
    method: 'POST',
    body: JSON.stringify(input),
  });
  return response.json();
}

export async function claimSepoliaTestTokens(): Promise<FaucetClaim> {
  const response = await bridgeRequest('/api/bridge/faucet/sepolia', { method: 'POST' });
  return response.json();
}
