import { ChainWalletPage } from '@/components/ChainWalletPage';

export default function TronPage() {
  return (
    <ChainWalletPage
      activeNav="tron"
      chain="TRON"
      title="Tron 钱包"
      subtitle="Tron Nile 托管钱包 · TRX 测试充值"
      emptyText="登录后查看 Tron Nile 托管钱包地址"
      nativeAsset="TRX"
      networkName="Nile"
      scannerState="模拟确认"
      custodyState="AES 托管"
    />
  );
}
