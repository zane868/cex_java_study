import { useCallback, useEffect, useMemo, useState } from 'react';
import { Activity, Copy, RefreshCw, ShieldCheck, Wallet } from 'lucide-react';
import { GateShell, type GateNav } from '@/components/GateShell';
import { useGateAuth } from '@/hooks/useGateAuth';
import { signInWithSupabase } from '@/services/auth';
import {
  depositNetworks,
  fetchDeposits,
  fetchWalletOverview,
  simulateDeposit,
  type ChainDeposit,
  type WalletAsset,
} from '@/services/assets';

type ChainWalletPageProps = {
  activeNav: GateNav;
  chain: string;
  title: string;
  subtitle: string;
  emptyText: string;
  nativeAsset: string;
  networkName: string;
  scannerState: string;
  custodyState: string;
};

function shortValue(value: string) {
  if (value.length <= 18) {
    return value;
  }
  return `${value.slice(0, 10)}...${value.slice(-8)}`;
}

function nextTxHash(chain: string) {
  const stamp = Date.now().toString(16);
  return chain === 'TRON' ? `tron-${stamp}` : `sol-${stamp}`;
}

function fullNetworkLabel(asset?: WalletAsset) {
  if (!asset) {
    return '等待同步';
  }
  return `${asset.asset} · ${asset.label}`;
}

export function ChainWalletPage({
  activeNav,
  chain,
  title,
  subtitle,
  emptyText,
  nativeAsset,
  networkName,
  scannerState,
  custodyState,
}: ChainWalletPageProps) {
  const { loggedIn } = useGateAuth();
  const chainNetworks = useMemo(() => depositNetworks.filter((item) => item.chain === chain), [chain]);
  const [walletAssets, setWalletAssets] = useState<WalletAsset[]>([]);
  const [deposits, setDeposits] = useState<ChainDeposit[]>([]);
  const [selected, setSelected] = useState(chainNetworks[0]);
  const [amount, setAmount] = useState(chain === 'TRON' ? '100' : '1.5');
  const [txHash, setTxHash] = useState(nextTxHash(chain));
  const [confirmations, setConfirmations] = useState('3');
  const [loading, setLoading] = useState(false);
  const [status, setStatus] = useState('等待登录同步钱包');

  const chainAssets = useMemo(
    () => walletAssets.filter((asset) => asset.chain === chain),
    [chain, walletAssets],
  );
  const chainDeposits = useMemo(
    () => deposits.filter((deposit) => deposit.chain === chain),
    [chain, deposits],
  );
  const availableTotal = useMemo(
    () => chainAssets.reduce((sum, asset) => sum + Number(asset.available), 0),
    [chainAssets],
  );
  const primaryAsset = useMemo(
    () => chainAssets.find((asset) => asset.asset === nativeAsset) ?? chainAssets[0],
    [chainAssets, nativeAsset],
  );

  const refresh = useCallback(async (silent = false) => {
    if (!silent) {
      setLoading(true);
    }
    try {
      const [wallet, depositRows] = await Promise.all([fetchWalletOverview(), fetchDeposits()]);
      setWalletAssets(wallet.assets);
      setDeposits(depositRows);
      if (!silent) {
        setStatus('钱包地址已同步');
      }
    } catch (error) {
      if (!silent) {
        setStatus(`同步失败：${error instanceof Error ? error.message : 'unknown error'}`);
      }
    } finally {
      if (!silent) {
        setLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    if (loggedIn) {
      void refresh();
    }
  }, [loggedIn, refresh]);

  useEffect(() => {
    if (!loggedIn) {
      return undefined;
    }
    const timer = window.setInterval(() => {
      if (document.visibilityState === 'visible') {
        void refresh(true);
      }
    }, 15000);
    return () => window.clearInterval(timer);
  }, [loggedIn, refresh]);

  const handleDeposit = async () => {
    if (!selected) {
      return;
    }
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
      setStatus(`${deposit.asset} ${deposit.amount} · ${deposit.status}`);
      setTxHash(nextTxHash(chain));
      await refresh();
    } catch (error) {
      setStatus(`充值失败：${error instanceof Error ? error.message : 'unknown error'}`);
    } finally {
      setLoading(false);
    }
  };

  return (
    <GateShell activeNav={activeNav}>
      <div className="gate-page gate-chain-page">
        <section className="gate-chain-hero">
          <div className="gate-chain-hero-main">
            <div className="gate-chain-kicker">
              <span>{networkName}</span>
              <span>{custodyState}</span>
            </div>
            <h1 className="gate-page-title">{title}</h1>
            <p className="gate-page-desc">{subtitle}</p>
          </div>
          <div className="gate-chain-hero-actions">
            {loggedIn ? (
              <button className="gate-icon-command" onClick={() => void refresh()} disabled={loading} title="同步钱包">
                <RefreshCw size={16} />
                <span>{loading ? '同步中' : '同步'}</span>
              </button>
            ) : (
              <button className="gate-deposit-btn" onClick={() => signInWithSupabase()}>
                GitHub 登录
              </button>
            )}
          </div>
        </section>

        <div className="gate-chain-status-row">
          <div className="gate-chain-status-item">
            <Wallet size={16} />
            <span>托管地址</span>
            <strong>{loggedIn ? chainAssets.length : 0}</strong>
          </div>
          <div className="gate-chain-status-item">
            <Activity size={16} />
            <span>扫链状态</span>
            <strong>{scannerState}</strong>
          </div>
          <div className="gate-chain-status-item">
            <ShieldCheck size={16} />
            <span>可用合计</span>
            <strong>{loggedIn ? availableTotal.toLocaleString(undefined, { maximumFractionDigits: 8 }) : '0.00'}</strong>
          </div>
        </div>

        {!loggedIn ? (
          <section className="gate-chain-login-panel">
            <Wallet size={24} />
            <strong>{emptyText}</strong>
            <button className="gate-submit login" onClick={() => signInWithSupabase()}>
              GitHub 授权登录
            </button>
          </section>
        ) : (
          <div className="gate-chain-workspace">
            <section className="gate-chain-primary">
              <div className="gate-section-head">主充值地址</div>
              <div className="gate-chain-address-panel">
                <span>{fullNetworkLabel(primaryAsset)}</span>
                <strong>{primaryAsset ? shortValue(primaryAsset.address) : '等待分配'}</strong>
                <button
                  className="gate-icon-command"
                  disabled={!primaryAsset?.address}
                  onClick={() => primaryAsset?.address && navigator.clipboard.writeText(primaryAsset.address)}
                  title="复制地址"
                >
                  <Copy size={16} />
                  <span>复制</span>
                </button>
              </div>
              <div className="gate-chain-asset-list">
                {chainAssets.map((asset) => (
                  <button
                    className={`gate-chain-asset-row ${selected?.asset === asset.asset && selected.network === asset.network ? 'active' : ''}`}
                    key={`${asset.asset}-${asset.chain}-${asset.network}`}
                    onClick={() => {
                      const next = chainNetworks.find((item) => item.asset === asset.asset && item.network === asset.network);
                      if (next) {
                        setSelected(next);
                      }
                    }}
                  >
                    <span>
                      <strong>{asset.asset}</strong>
                      <em>{asset.label}</em>
                    </span>
                    <b>{asset.available}</b>
                  </button>
                ))}
              </div>
            </section>

            {selected && (
              <section className="gate-chain-action">
                <div className="gate-section-head">测试充值</div>
                <div className="gate-chain-action-body">
                  <div className="gate-chain-selected">
                    <span>当前网络</span>
                    <strong>{selected.label}</strong>
                    <em>{status}</em>
                  </div>
                  <label>
                    网络资产
                    <select
                      value={`${selected.asset}:${selected.chain}:${selected.network}`}
                      onChange={(event) => {
                        const next = chainNetworks.find((item) => `${item.asset}:${item.chain}:${item.network}` === event.target.value);
                        if (next) {
                          setSelected(next);
                        }
                      }}
                    >
                      {chainNetworks.map((item) => (
                        <option key={`${item.asset}-${item.chain}-${item.network}`} value={`${item.asset}:${item.chain}:${item.network}`}>
                          {item.label}
                        </option>
                      ))}
                    </select>
                  </label>
                  <label>
                    Tx
                    <input value={txHash} onChange={(event) => setTxHash(event.target.value)} />
                  </label>
                  <div className="gate-chain-form-pair">
                    <label>
                      数量
                      <input value={amount} onChange={(event) => setAmount(event.target.value)} />
                    </label>
                    <label>
                      确认数
                      <input value={confirmations} onChange={(event) => setConfirmations(event.target.value)} />
                    </label>
                  </div>
                  <button className="gate-submit login" disabled={loading} onClick={handleDeposit}>
                    {loading ? '确认中...' : '模拟入账'}
                  </button>
                </div>
              </section>
            )}
          </div>
        )}

        {loggedIn && (
          <section className="gate-section">
            <div className="gate-section-head">充值记录</div>
            <div className="gate-section-body">
              {chainDeposits.length === 0 ? (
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
                  {chainDeposits.map((deposit) => (
                    <div className="gate-table-row gate-table-row-5" key={deposit.id}>
                      <span>{deposit.asset}</span>
                      <span>{deposit.amount}</span>
                      <span>{deposit.confirmations}/{deposit.requiredConfirmations}</span>
                      <span>{deposit.status}</span>
                      <span>{shortValue(deposit.txHash)}</span>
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
