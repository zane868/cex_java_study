import 'dotenv/config';
import fs from 'node:fs';
import path from 'node:path';

const networks = {
  sepolia: {
    chainId: 11155111,
    apiUrl: 'https://api.etherscan.io/v2/api',
  },
  baseSepolia: {
    chainId: 84532,
    apiUrl: 'https://api.etherscan.io/v2/api',
  },
};

const networkName = process.argv[2];
const contractAddress = process.argv[3];
const network = networks[networkName];

if (!network || !contractAddress) {
  console.error('Usage: node scripts/verify-claimable-usdt.mjs baseSepolia <contractAddress>');
  process.exit(1);
}

const apiKey = process.env.BASESCAN_API_KEY || process.env.ETHERSCAN_API_KEY;
if (!apiKey) {
  console.error('Missing BASESCAN_API_KEY or ETHERSCAN_API_KEY in .env');
  process.exit(1);
}

const standardJsonPath = path.join(process.cwd(), 'verification', 'ClaimableUSDT.standard-json-input.json');
if (!fs.existsSync(standardJsonPath)) {
  console.error('Missing verification JSON. Run npm run contracts:verify-input first.');
  process.exit(1);
}

const sourceCode = fs.readFileSync(standardJsonPath, 'utf8');
const submitPayload = new URLSearchParams({
  apikey: apiKey,
  module: 'contract',
  action: 'verifysourcecode',
  contractaddress: contractAddress,
  sourceCode,
  codeformat: 'solidity-standard-json-input',
  contractname: 'ClaimableUSDT.sol:ClaimableUSDT',
  compilerversion: 'v0.8.35+commit.47b9dedd',
  optimizationUsed: '1',
  runs: '200',
  constructorArguements: '',
  evmversion: '',
  licenseType: '3',
});

const apiUrl = `${network.apiUrl}?chainid=${network.chainId}`;
console.log(`Submitting verification to ${networkName} (${apiUrl})`);
const submit = await postForm(apiUrl, submitPayload);
console.log(JSON.stringify(maskApiResponse(submit), null, 2));

if (submit.status !== '1' && !/already verified/i.test(submit.result ?? '')) {
  process.exit(1);
}

if (/already verified/i.test(submit.result ?? '')) {
  process.exit(0);
}

const guid = submit.result;
for (let attempt = 1; attempt <= 30; attempt++) {
  await sleep(5000);
  const result = await checkGuid(apiUrl, apiKey, guid);
  console.log(`check ${attempt}: ${result.status} ${result.result}`);
  if (result.status === '1') {
    process.exit(0);
  }
  if (!/pending|in queue|already verified/i.test(result.result ?? '')) {
    process.exit(1);
  }
}

console.error('Verification still pending after polling timeout.');
process.exit(1);

async function postForm(url, body) {
  const response = await fetch(url, {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body,
  });
  return response.json();
}

async function checkGuid(url, key, guid) {
  const params = new URLSearchParams({
    apikey: key,
    module: 'contract',
    action: 'checkverifystatus',
    guid,
  });
  const separator = url.includes('?') ? '&' : '?';
  const response = await fetch(`${url}${separator}${params.toString()}`);
  return response.json();
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function maskApiResponse(value) {
  return {
    ...value,
    result: typeof value.result === 'string' && value.result.length > 64 ? `${value.result.slice(0, 12)}...` : value.result,
  };
}
