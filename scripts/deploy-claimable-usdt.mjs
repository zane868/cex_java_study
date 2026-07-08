import 'dotenv/config';
import fs from 'node:fs';
import path from 'node:path';
import { ContractFactory, JsonRpcProvider, Wallet, formatEther } from 'ethers';
import './compile-contracts.mjs';

const networks = {
  sepolia: {
    name: 'sepolia',
    chainId: 11155111,
    rpcUrl: process.env.EVM_SEPOLIA_RPC_URL,
    scannerEnvName: 'EVM_SEPOLIA_USDT_CONTRACT',
  },
  baseSepolia: {
    name: 'baseSepolia',
    chainId: 84532,
    rpcUrl: process.env.EVM_BASE_SEPOLIA_RPC_URL,
    scannerEnvName: 'EVM_BASE_SEPOLIA_USDT_CONTRACT',
  },
};

const target = process.argv[2];
const selectedNetworks =
  target === 'all'
    ? Object.values(networks)
    : networks[target]
      ? [networks[target]]
      : [];

if (selectedNetworks.length === 0) {
  console.error('Usage: npm run deploy:usdt:sepolia | npm run deploy:usdt:base-sepolia | npm run deploy:usdt:all');
  process.exit(1);
}

const privateKey = process.env.DEPLOYER_PRIVATE_KEY;
if (!privateKey) {
  console.error('Missing DEPLOYER_PRIVATE_KEY. Put it in .env or export it for this shell only.');
  process.exit(1);
}

const artifact = JSON.parse(fs.readFileSync(path.join(process.cwd(), 'artifacts', 'ClaimableUSDT.json'), 'utf8'));
const deploymentsDir = path.join(process.cwd(), 'deployments');
fs.mkdirSync(deploymentsDir, { recursive: true });

for (const network of selectedNetworks) {
  await deployToNetwork(network);
}

async function deployToNetwork(network) {
  if (!network.rpcUrl) {
    throw new Error(`Missing RPC URL for ${network.name}`);
  }

  const provider = new JsonRpcProvider(network.rpcUrl, network.chainId);
  const signer = new Wallet(privateKey, provider);
  const actualNetwork = await provider.getNetwork();
  if (Number(actualNetwork.chainId) !== network.chainId) {
    throw new Error(`RPC chainId mismatch for ${network.name}: expected ${network.chainId}, got ${actualNetwork.chainId}`);
  }

  const balance = await provider.getBalance(signer.address);
  console.log(`\n${network.name}`);
  console.log(`deployer: ${signer.address}`);
  console.log(`balance: ${formatEther(balance)} ETH`);
  if (balance === 0n) {
    throw new Error(`${network.name} deployer has no test ETH`);
  }

  const factory = new ContractFactory(artifact.abi, artifact.bytecode, signer);
  const contract = await factory.deploy();
  const deploymentTx = contract.deploymentTransaction();
  console.log(`tx: ${deploymentTx.hash}`);
  await contract.waitForDeployment();
  const address = await contract.getAddress();
  const receipt = await deploymentTx.wait();

  const deployment = {
    network: network.name,
    chainId: network.chainId,
    contractName: 'ClaimableUSDT',
    address,
    deployer: signer.address,
    transactionHash: deploymentTx.hash,
    blockNumber: receipt.blockNumber,
    scannerEnv: `${network.scannerEnvName}=${address}`,
    deployedAt: new Date().toISOString(),
  };
  fs.writeFileSync(
    path.join(deploymentsDir, `ClaimableUSDT.${network.name}.json`),
    JSON.stringify(deployment, null, 2),
  );

  console.log(`address: ${address}`);
  console.log(`set backend env: ${network.scannerEnvName}=${address}`);
}
