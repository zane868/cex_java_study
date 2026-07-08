import { ChainWalletPage } from '@/components/ChainWalletPage';

export default function SolanaPage() {
  return (
    <ChainWalletPage
      activeNav="solana"
      chain="SOLANA"
      title="Solana 钱包"
      subtitle="Solana Devnet 托管钱包 · SOL 测试充值"
      emptyText="登录后查看 Solana Devnet 托管钱包地址"
      nativeAsset="SOL"
      networkName="Devnet"
      scannerState="模拟确认"
      custodyState="AES 托管"
    />
  );
}
