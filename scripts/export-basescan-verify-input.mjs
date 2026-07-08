import fs from 'node:fs';
import path from 'node:path';

const rootDir = process.cwd();
const source = fs.readFileSync(path.join(rootDir, 'contracts', 'ClaimableUSDT.sol'), 'utf8');
const verifyDir = path.join(rootDir, 'verification');
fs.mkdirSync(verifyDir, { recursive: true });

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
        '*': ['abi', 'evm.bytecode', 'evm.deployedBytecode', 'metadata'],
      },
    },
  },
};

const outputPath = path.join(verifyDir, 'ClaimableUSDT.standard-json-input.json');
fs.writeFileSync(outputPath, JSON.stringify(input, null, 2));
console.log(outputPath);
