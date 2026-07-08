import fs from 'node:fs';
import path from 'node:path';
import solc from 'solc';

const rootDir = process.cwd();
const contractPath = path.join(rootDir, 'contracts', 'ClaimableUSDT.sol');
const source = fs.readFileSync(contractPath, 'utf8');

const input = {
  language: 'Solidity',
  sources: {
    'ClaimableUSDT.sol': {
      content: source,
    },
  },
  settings: {
    optimizer: {
      enabled: true,
      runs: 200,
    },
    outputSelection: {
      '*': {
        '*': ['abi', 'evm.bytecode.object'],
      },
    },
  },
};

const output = JSON.parse(solc.compile(JSON.stringify(input)));
const errors = output.errors ?? [];
const fatalErrors = errors.filter((item) => item.severity === 'error');
for (const error of errors) {
  const prefix = error.severity === 'error' ? 'error' : 'warn';
  console.error(`[${prefix}] ${error.formattedMessage.trim()}`);
}
if (fatalErrors.length > 0) {
  process.exit(1);
}

const contract = output.contracts['ClaimableUSDT.sol'].ClaimableUSDT;
const artifactsDir = path.join(rootDir, 'artifacts');
fs.mkdirSync(artifactsDir, { recursive: true });
fs.writeFileSync(
  path.join(artifactsDir, 'ClaimableUSDT.json'),
  JSON.stringify(
    {
      contractName: 'ClaimableUSDT',
      abi: contract.abi,
      bytecode: `0x${contract.evm.bytecode.object}`,
      compiler: solc.version(),
    },
    null,
    2,
  ),
);

console.log(`Compiled ClaimableUSDT with ${solc.version()}`);
