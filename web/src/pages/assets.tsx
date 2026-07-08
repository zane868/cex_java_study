import { useEffect, useMemo, useState } from 'react';
import { Link } from 'umi';
import { GateShell } from '@/components/GateShell';
import { useGateAuth } from '@/hooks/useGateAuth';
import { walletSteps } from '@/services/market';
import { signInWithSupabase } from '@/services/auth';
import {
  depositNetworks,
  fetchDeposits,
  fetchWalletOverview,
  simulateDeposit,
  type ChainDeposit,
  type WalletAsset,
} from '@/services/assets';

function fiatValue(asset: WalletAsset) {
  const price = asset.asset === 'ETH' ? 3418.42 : asset.asset === 'SOL' ? 148.62 : asset.asset === 'TRX' ? 0.1278 : 1;
  return Number(asset.available) * price;
}

function shortAddress(address: string) {
  if (address.length <= 14) {
    return address;
  }
  return `${address.slice(0, 8)}...${address.slice(-6)}`;
}

export default function AssetsPage() {
  const { loggedIn } = useGateAuth();
  const [walletAssets, setWalletAssets] = useState<WalletAsset[]>([]);
  const [deposits, setDeposits] = useState<ChainDeposit[]>([]);
  const [loading, setLoading] = useState(false);
  const [status, setStatus] = useState('登录后生成测试网充值地址');
  const [selected, setSelected] = useState(depositNetworks[0]);
  const [amount, setAmount] = useState('0.25');
  const [txHash, setTxHash] = useState(`0x${Date.now().toString(16)}demo`);
  const [confirmations, setConfirmations] = useState('3');

  const totalValue = useMemo(
    () => walletAssets.reduce((sum, asset) => sum + fiatValue(asset), 0),
    [walletAssets],
  );
  const frozenValue = useMemo(
    () => walletAssets.reduce((sum, asset) => sum + Number(asset.frozen), 0),
    [walletAssets],
  );

  const refreshAssets = async () => {
    setLoading(true);
    try {
      const [wallet, depositRows] = await Promise.all([
        fetchWalletOverview(),
        fetchDeposits(),
      ]);
      setWalletAssets(wallet.assets);
      setDeposits(depositRows);
      setStatus('链上充值地址已同步');
    } catch (error) {
      setStatus(`资产接口异常：${error instanceof Error ? error.message : 'unknown error'}`);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    if (loggedIn) {
      refreshAssets();
    }
  }, [loggedIn]);

  const handleDeposit = async () => {
    setLoading(true);
    try {
      const deposit = await simulateDeposit({
        asset: selected.asset,
        chain: selected.chain,
        network: selected.network,
        txHash,
        amount,
        confirmations: Number(confirmations || 0),
      });
      setStatus(`充值 ${deposit.amount} ${deposit.asset} · ${deposit.status}`);
      setTxHash(`0x${Date.now().toString(16)}demo`);
      await refreshAssets();
    } catch (error) {
      setStatus(`充值失败：${error instanceof Error ? error.message : 'unknown error'}`);
    } finally {
      setLoading(false);
    }
  };

  return (
    <GateShell activeNav="assets">
      <div className="gate-page">
        <div className="gate-page-head">
          <div>
            <h1 className="gate-page-title">资产总览</h1>
            <p className="gate-page-desc">测试网托管钱包 · Sepolia / Base Sepolia / Solana Devnet / Tron Nile</p>
          </div>
          {loggedIn && (
            <Link className="gate-deposit-btn gate-page-action" to="/assets#deposit">
              充值
            </Link>
          )}
        </div>

        <div className="gate-summary-bar">
          <div className="gate-summary-card">
            <span>总资产估值</span>
            <strong>{loggedIn ? `${totalValue.toLocaleString(undefined, { maximumFractionDigits: 2 })} USD` : '0.00 USD'}</strong>
          </div>
          <div className="gate-summary-card">
            <span>资产条目</span>
            <strong>{loggedIn ? walletAssets.length : 0}</strong>
          </div>
          <div className="gate-summary-card">
            <span>冻结中</span>
            <strong>{loggedIn ? `${frozenValue.toLocaleString(undefined, { maximumFractionDigits: 8 })}` : '0.00'}</strong>
          </div>
          <Link className="gate-summary-card gate-chain-link" to="/solana">
            <span>Solana Devnet</span>
            <strong>SOL 钱包</strong>
          </Link>
          <Link className="gate-summary-card gate-chain-link" to="/tron">
            <span>Tron Nile</span>
            <strong>TRX 钱包</strong>
          </Link>
        </div>

        <section className="gate-section" id="deposit">
          <div className="gate-section-head">充值流程</div>
          <div className="gate-wallet-steps">
            {walletSteps.map((step) => (
              <div className={`gate-wallet-step ${step.state}`} key={step.label}>
                <strong>{step.label}</strong>
                <span>{step.value}</span>
              </div>
            ))}
          </div>
          {loggedIn && (
            <div className="gate-deposit-simulator">
              <div>
                <strong>模拟链上充值确认</strong>
                <span>{status}</span>
              </div>
              <label>
                网络资产
                <select
                  value={`${selected.asset}:${selected.chain}:${selected.network}`}
                  onChange={(event) => {
                    const next = depositNetworks.find((item) => `${item.asset}:${item.chain}:${item.network}` === event.target.value);
                    if (next) {
                      setSelected(next);
                    }
                  }}
                >
                  {depositNetworks.map((item) => (
                    <option key={`${item.asset}-${item.chain}-${item.network}`} value={`${item.asset}:${item.chain}:${item.network}`}>
                      {item.label}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                Tx Hash
                <input value={txHash} onChange={(event) => setTxHash(event.target.value)} />
              </label>
              <label>
                数量
                <input value={amount} onChange={(event) => setAmount(event.target.value)} />
              </label>
              <label>
                确认数
                <input value={confirmations} onChange={(event) => setConfirmations(event.target.value)} />
              </label>
              <button className="gate-submit login" disabled={loading} onClick={handleDeposit}>
                {loading ? '确认中...' : '模拟确认入账'}
              </button>
            </div>
          )}
        </section>

        <section className="gate-section">
          <div className="gate-section-head">资产钱包</div>
          <div className="gate-section-body">
            {loggedIn ? (
              <div className="gate-asset-grid">
                {walletAssets.map((asset) => (
                  <div className="gate-asset-card" key={`${asset.asset}-${asset.chain}-${asset.network}`}>
                    <strong>{asset.asset}</strong>
                    <span>{asset.label}</span>
                    <div className="gate-asset-balance">
                      可用 {asset.available} · 冻结 {asset.frozen}
                    </div>
                    <button className="gate-asset-address" onClick={() => navigator.clipboard.writeText(asset.address)}>
                      {shortAddress(asset.address)}
                    </button>
                    <em>{asset.address ? '充值地址已分配' : '等待分配'}</em>
                    <b>${fiatValue(asset).toLocaleString(undefined, { maximumFractionDigits: 2 })}</b>
                  </div>
                ))}
              </div>
            ) : (
              <div className="gate-empty-block">
                <p>登录后查看测试网热钱包资产与充值地址</p>
                <button className="gate-submit login" onClick={() => signInWithSupabase()}>
                  GitHub 授权登录
                </button>
              </div>
            )}
          </div>
        </section>

        {loggedIn && (
          <section className="gate-section">
            <div className="gate-section-head">最近充值</div>
            <div className="gate-section-body">
              {deposits.length === 0 ? (
                <div className="gate-empty">暂无充值记录</div>
              ) : (
                <>
                  <div className="gate-table-head gate-table-head-5">
                    <span>资产</span>
                    <span>数量</span>
                    <span>确认</span>
                    <span>状态</span>
                    <span>Tx</span>
                  </div>
                  {deposits.map((deposit) => (
                    <div className="gate-table-row gate-table-row-5" key={deposit.id}>
                      <span>{deposit.asset}</span>
                      <span>{deposit.amount}</span>
                      <span>{deposit.confirmations}/{deposit.requiredConfirmations}</span>
                      <span>{deposit.status}</span>
                      <span>{shortAddress(deposit.txHash)}</span>
                    </div>
                  ))}
                </>
              )}
            </div>
          </section>
        )}
      </div>
    </GateShell>
  );
}
