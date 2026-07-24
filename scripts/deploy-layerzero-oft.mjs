import { spawnSync } from 'node:child_process';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import dotenv from 'dotenv';
import { ethers } from 'ethers';

const repositoryRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const contractDirectory = path.join(repositoryRoot, 'contracts', 'layerzero-oft');
dotenv.config({ path: path.join(repositoryRoot, '.env.ops.local') });

const privateKey = process.env.LAYERZERO_EVM_DEPLOYER_PRIVATE_KEY;
if (!privateKey) {
  throw new Error('LAYERZERO_EVM_DEPLOYER_PRIVATE_KEY is missing from .env.ops.local');
}

const networks = [
  {
    hardhatName: 'sepolia',
    rpcEnv: 'LAYERZERO_SEPOLIA_RPC_URL',
    fallbackRpc: 'https://ethereum-sepolia-rpc.publicnode.com',
    expectedChainId: 11155111n,
    nativeDecimals: 18,
  },
  {
    hardhatName: 'base-sepolia',
    rpcEnv: 'LAYERZERO_BASE_SEPOLIA_RPC_URL',
    fallbackRpc: 'https://sepolia.base.org',
    expectedChainId: 84532n,
    nativeDecimals: 18,
  },
  {
    hardhatName: 'tron-testnet',
    rpcEnv: 'LAYERZERO_TRON_SHASTA_RPC_URL',
    fallbackRpc: 'https://api.shasta.trongrid.io/jsonrpc',
    expectedChainId: 2494104990n,
    nativeDecimals: 6,
  },
];

const wallet = new ethers.Wallet(privateKey);
console.log(`LayerZero protocol deployer: ${wallet.address}`);

for (const network of networks) {
  const rpcUrl = process.env[network.rpcEnv] || network.fallbackRpc;
  const provider = new ethers.JsonRpcProvider(rpcUrl);
  const actualNetwork = await provider.getNetwork();
  if (actualNetwork.chainId !== network.expectedChainId) {
    throw new Error(
      `${network.hardhatName} chain ID mismatch: expected ${network.expectedChainId}, got ${actualNetwork.chainId}`,
    );
  }
  const balance = await provider.getBalance(wallet.address);
  console.log(
    `${network.hardhatName}: chain ${actualNetwork.chainId}, native balance ${ethers.formatUnits(balance, network.nativeDecimals)}`,
  );
  if (balance === 0n) {
    throw new Error(`${network.hardhatName} deployer has no native testnet gas`);
  }
}

const childEnvironment = {
  ...process.env,
  PRIVATE_KEY: privateKey,
  RPC_URL_SEPOLIA: process.env.LAYERZERO_SEPOLIA_RPC_URL || networks[0].fallbackRpc,
  RPC_URL_BASE_SEPOLIA: process.env.LAYERZERO_BASE_SEPOLIA_RPC_URL || networks[1].fallbackRpc,
  RPC_URL_TRON_TESTNET: process.env.LAYERZERO_TRON_SHASTA_RPC_URL || networks[2].fallbackRpc,
};

for (const network of networks) {
  const result = spawnSync(
    'pnpm',
    ['hardhat', 'deploy', '--network', network.hardhatName, '--tags', 'YoutiaoTestnetUSDT'],
    {
      cwd: contractDirectory,
      env: childEnvironment,
      stdio: 'inherit',
    },
  );
  if (result.status !== 0) {
    throw new Error(`${network.hardhatName} OFT deployment failed`);
  }
}
