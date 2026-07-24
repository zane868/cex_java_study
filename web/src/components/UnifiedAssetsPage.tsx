import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'umi';
import {
  ArrowDownToLine,
  ArrowLeftRight,
  Bot,
  Check,
  ChevronRight,
  CircleDollarSign,
  Copy,
  History,
  Network,
  RefreshCw,
  Search,
  ShieldCheck,
  WalletCards,
} from 'lucide-react';
import { GateShell, type GateNav } from '@/components/GateShell';
import { LoadingSkeleton } from '@/components/LoadingSkeleton';
import { useGateAuth } from '@/hooks/useGateAuth';
import { signInWithSupabase } from '@/services/auth';
import {
  DEFAULT_ASSET_USD_PRICES,
  depositNetworks,
  fetchAssetUsdPrices,
  fetchDeposits,
  fetchWalletOverview,
  simulateDeposit,
  type ChainDeposit,
  type ChainWallet,
  type WalletAsset,
} from '@/services/assets';

type SupportedChain = 'EVM' | 'SOLANA' | 'TRON';

type UnifiedAssetsPageProps = {
  initialChain?: SupportedChain;
};

type AssetGroup = {
  asset: string;
  available: number;
  frozen: number;
  rows: WalletAsset[];
};

const assetNames: Record<string, string> = {
  BTC: 'Bitcoin',
  ETH: 'Ethereum',
  LINK: 'Chainlink',
  SOL: 'Solana',
  TRX: 'TRON',
  USDC: 'USD Coin',
  USDT: 'Tether',
};

const assetLogos: Record<string, string> = {
  BTC: '/coins/btc.png',
  ETH: '/coins/eth.png',
  LINK: '/coins/link.svg',
  SOL: '/coins/sol.png',
  TRX: '/coins/trx.png',
  USDC: '/coins/usdc.svg',
  USDT: '/coins/usdt.png',
};

const chainMeta: Record<SupportedChain, { label: string; route: string; network: string }> = {
  EVM: { label: 'EVM 钱包', route: '/assets', network: 'Sepolia / Base Sepolia' },
  SOLANA: { label: 'Solana 钱包', route: '/solana', network: 'Solana Devnet' },
  TRON: { label: 'Tron 钱包', route: '/tron', network: 'Tron Nile' },
};

function defaultNetwork(chain?: SupportedChain) {
  return depositNetworks.find((network) => !chain || network.chain === chain) ?? depositNetworks[0];
}

function nextTxHash(chain: string) {
  const stamp = Date.now().toString(16);
  if (chain === 'TRON') {
    return `tron-${stamp}`;
  }
  if (chain === 'SOLANA') {
    return `sol-${stamp}`;
  }
  return `0x${stamp}demo`;
}

function shortValue(value: string, leading = 9, trailing = 7) {
  if (!value || value.length <= leading + trailing + 3) {
    return value || '等待分配';
  }
  return `${value.slice(0, leading)}...${value.slice(-trailing)}`;
}

function formatAmount(value: number, maximumFractionDigits = 8) {
  return value.toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits });
}

function statusLabel(status: string) {
  return {
    CONFIRMING: '确认中',
    CONFIRMED: '已确认',
    CREDITED: '已入账',
  }[status] ?? status;
}

function AssetTableSkeleton() {
  return (
    <div className="asset-skeleton-list" aria-label="正在加载资产" role="status">
      {['eth', 'usdt', 'sol', 'trx'].map((asset) => (
        <div className="asset-table asset-table-row asset-skeleton-row" key={asset}>
          <div className="asset-coin-cell"><LoadingSkeleton className="circle" /><LoadingSkeleton className="text medium" /></div>
          <LoadingSkeleton className="text wide" />
          <LoadingSkeleton className="text medium" />
          <LoadingSkeleton className="text short" />
          <LoadingSkeleton className="text wide" />
          <LoadingSkeleton className="button" />
        </div>
      ))}
    </div>
  );
}

export function UnifiedAssetsPage({ initialChain }: UnifiedAssetsPageProps) {
  const activeNav: GateNav = initialChain === 'SOLANA' ? 'solana' : initialChain === 'TRON' ? 'tron' : 'assets';
  const { loggedIn } = useGateAuth();
  const [walletAssets, setWalletAssets] = useState<WalletAsset[]>([]);
  const [chainWallets, setChainWallets] = useState<ChainWallet[]>([]);
  const [deposits, setDeposits] = useState<ChainDeposit[]>([]);
  const [selected, setSelected] = useState(defaultNetwork(initialChain));
  const [search, setSearch] = useState('');
  const [hideSmall, setHideSmall] = useState(false);
  const [amount, setAmount] = useState(initialChain === 'TRON' ? '100' : '1');
  const [txHash, setTxHash] = useState(nextTxHash(defaultNetwork(initialChain).chain));
  const [confirmations, setConfirmations] = useState('3');
  const [loading, setLoading] = useState(false);
  const [initialLoadComplete, setInitialLoadComplete] = useState(false);
  const [copied, setCopied] = useState(false);
  const [status, setStatus] = useState('请选择币种和充值网络');
  const [priceByAsset, setPriceByAsset] = useState<Record<string, number>>(DEFAULT_ASSET_USD_PRICES);

  const visibleWalletAssets = useMemo(
    () => initialChain ? walletAssets.filter((asset) => asset.chain === initialChain) : walletAssets,
    [initialChain, walletAssets],
  );

  const assetGroups = useMemo(() => {
    const grouped = new Map<string, AssetGroup>();
    visibleWalletAssets.forEach((row) => {
      const current = grouped.get(row.asset) ?? { asset: row.asset, available: 0, frozen: 0, rows: [] };
      current.available += Number(row.available);
      current.frozen += Number(row.frozen);
      current.rows.push(row);
      grouped.set(row.asset, current);
    });
    return [...grouped.values()].filter((group) => {
      const matchesSearch = `${group.asset} ${assetNames[group.asset] ?? ''}`.toLowerCase().includes(search.trim().toLowerCase());
      const fiat = (group.available + group.frozen) * (priceByAsset[group.asset] ?? 0);
      return matchesSearch && (!hideSmall || fiat >= 1);
    });
  }, [hideSmall, priceByAsset, search, visibleWalletAssets]);

  const totalValue = useMemo(
    () => visibleWalletAssets.reduce((sum, asset) => sum + (Number(asset.available) + Number(asset.frozen)) * (priceByAsset[asset.asset] ?? 0), 0),
    [priceByAsset, visibleWalletAssets],
  );

  const availableValue = useMemo(
    () => visibleWalletAssets.reduce((sum, asset) => sum + Number(asset.available) * (priceByAsset[asset.asset] ?? 0), 0),
    [priceByAsset, visibleWalletAssets],
  );

  const frozenValue = Math.max(0, totalValue - availableValue);
  const selectedWallet = chainWallets.find((wallet) => wallet.chain === selected.chain);
  const selectedAddress = selectedWallet?.address
    ?? walletAssets.find((asset) => asset.chain === selected.chain)?.address
    ?? '';
  const selectedDeposits = deposits.filter((deposit) => !initialChain || deposit.chain === initialChain);
  const initialLoading = loggedIn && !initialLoadComplete;

  const refresh = useCallback(async (silent = false) => {
    if (!silent) {
      setLoading(true);
    }
    try {
      const [wallet, depositRows] = await Promise.all([fetchWalletOverview(), fetchDeposits()]);
      const prices = silent ? null : await fetchAssetUsdPrices(wallet.assets.map((asset) => asset.asset));
      setWalletAssets(wallet.assets);
      setChainWallets(wallet.chainWallets ?? []);
      setDeposits(depositRows);
      if (prices) {
        setPriceByAsset(prices);
      }
      if (!silent) {
        setStatus('钱包地址与充值记录已同步');
      }
    } catch (error) {
      if (!silent) {
        setStatus(`同步失败：${error instanceof Error ? error.message : 'unknown error'}`);
      }
    } finally {
      setInitialLoadComplete(true);
      if (!silent) {
        setLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    if (loggedIn) {
      setInitialLoadComplete(false);
      void refresh();
    } else {
      setInitialLoadComplete(false);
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

  useEffect(() => {
    if (window.location.hash === '#deposit') {
      window.requestAnimationFrame(() => document.querySelector('#deposit')?.scrollIntoView({ behavior: 'smooth' }));
    }
  }, []);

  const selectAssetForDeposit = (asset: string) => {
    const network = depositNetworks.find((item) => item.asset === asset && (!initialChain || item.chain === initialChain));
    if (network) {
      setSelected(network);
      setTxHash(nextTxHash(network.chain));
      setStatus(`已选择 ${network.label}`);
      window.requestAnimationFrame(() => document.querySelector('#deposit')?.scrollIntoView({ behavior: 'smooth', block: 'start' }));
    }
  };

  const handleNetworkChange = (value: string) => {
    const network = depositNetworks.find((item) => `${item.asset}:${item.chain}:${item.network}` === value);
    if (network) {
      setSelected(network);
      setTxHash(nextTxHash(network.chain));
      setStatus(`已切换至 ${network.label}`);
    }
  };

  const copyAddress = async () => {
    if (!selectedAddress) {
      return;
    }
    await navigator.clipboard.writeText(selectedAddress);
    setCopied(true);
    window.setTimeout(() => setCopied(false), 1600);
  };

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
      setStatus(`${deposit.amount} ${deposit.asset} · ${statusLabel(deposit.status)}`);
      setTxHash(nextTxHash(selected.chain));
      await refresh();
    } catch (error) {
      setStatus(`充值失败：${error instanceof Error ? error.message : 'unknown error'}`);
    } finally {
      setLoading(false);
    }
  };

  const filteredNetworks = depositNetworks.filter((network) => !initialChain || network.chain === initialChain);

  return (
    <GateShell activeNav={activeNav}>
      <div className="asset-account-layout">
        <aside className="asset-account-sidebar">
          <div className="asset-side-title"><WalletCards size={18} />资金总览</div>
          <Link className={`asset-side-item${initialChain ? '' : ' active'}`} to="/assets"><CircleDollarSign size={17} />现货账户</Link>
          <div className="asset-side-group-label">托管钱包</div>
          {(Object.entries(chainMeta) as [SupportedChain, (typeof chainMeta)[SupportedChain]][]).map(([chain, meta]) => (
            <Link className={`asset-side-item${initialChain === chain ? ' chain-active' : ''}`} to={meta.route} key={chain}>
              <Network size={17} />
              <span>{meta.label}<small>{meta.network}</small></span>
            </Link>
          ))}
          <a className="asset-side-item" href="#deposit"><ArrowDownToLine size={17} />充值</a>
          <Link className="asset-side-item" to="/bridge"><ArrowLeftRight size={17} />跨链桥</Link>
          <a className="asset-side-item" href="#deposit-history"><History size={17} />充值记录</a>
          <button className="asset-side-item disabled" type="button"><Bot size={17} />机器人账户<em>即将开放</em></button>
        </aside>

        <div className="asset-account-main">
          <section className="asset-upgrade-strip">
            <div><ShieldCheck size={20} /><span>四链测试网资产已启用<small>私钥由后端加密保管 · 当前为测试网环境</small></span></div>
            <Link to="/orders">查看账户安全 <ChevronRight size={16} /></Link>
          </section>

          <header className="asset-account-heading">
            <div>
              <p>{initialChain ? `${chainMeta[initialChain].network} 充值` : '资金账户'}</p>
              <h1>现货账户</h1>
            </div>
            <div className="asset-account-actions">
              <a className="active" href="#deposit">充值</a>
              <button disabled>闪兑</button>
              <button disabled>提现</button>
              <button disabled>划转</button>
            </div>
          </header>

          <section className="asset-balance-card" aria-busy={initialLoading}>
            {initialLoading ? (
              <>
                <div className="asset-balance-main asset-balance-skeleton"><LoadingSkeleton className="text short" /><LoadingSkeleton className="metric" /><LoadingSkeleton className="text medium" /></div>
                <div className="asset-balance-split asset-balance-skeleton"><LoadingSkeleton className="text short" /><LoadingSkeleton className="text wide" /></div>
                <div className="asset-balance-split asset-balance-skeleton"><LoadingSkeleton className="text short" /><LoadingSkeleton className="text wide" /></div>
              </>
            ) : (
              <>
                <div className="asset-balance-main">
                  <span>总资产估值</span>
                  <strong>{loggedIn ? formatAmount(totalValue, 2) : '0.00'} <em>USD</em></strong>
                  <small>≈ {formatAmount(totalValue / 68000, 8)} BTC</small>
                </div>
                <div className="asset-balance-split"><span>可用资产</span><strong>{loggedIn ? formatAmount(availableValue, 2) : '0.00'} USD</strong></div>
                <div className="asset-balance-split"><span>冻结资产</span><strong>{loggedIn ? formatAmount(frozenValue, 2) : '0.00'} USD</strong></div>
              </>
            )}
            <button className="asset-refresh-btn" onClick={() => void refresh()} disabled={!loggedIn || loading} aria-label="刷新资产">
              <RefreshCw size={17} className={loading ? 'spinning' : ''} />
            </button>
          </section>

          <section className="asset-list-card">
            <div className="asset-list-toolbar">
              <h2>资产</h2>
              <div className="asset-search"><Search size={16} /><input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="搜索币种" /></div>
              <label className="asset-hide-small"><input type="checkbox" checked={hideSmall} onChange={(event) => setHideSmall(event.target.checked)} />隐藏 &lt; 1 USD 的资产</label>
            </div>
            <div className="asset-table asset-table-head">
              <span>币种</span><span>总资产</span><span>可用余额</span><span>冻结</span><span>网络 / 地址</span><span>操作</span>
            </div>
            <div className="asset-table-body">
              {initialLoading ? (
                <AssetTableSkeleton />
              ) : !loggedIn ? (
                <div className="asset-login-empty">
                  <WalletCards size={30} />
                  <strong>登录后查看现货账户与四链充值地址</strong>
                  <button onClick={() => signInWithSupabase()}>GitHub 授权登录</button>
                </div>
              ) : assetGroups.length === 0 ? (
                <div className="asset-login-empty"><strong>没有符合条件的资产</strong></div>
              ) : assetGroups.map((group) => {
                const total = group.available + group.frozen;
                const fiat = total * (priceByAsset[group.asset] ?? 0);
                const first = group.rows[0];
                return (
                  <div className="asset-table asset-table-row" key={group.asset}>
                    <div className="asset-coin-cell">
                      <img src={assetLogos[group.asset] ?? '/youtiao-cex-mark.png'} alt="" />
                      <span><strong>{group.asset}</strong><small>{assetNames[group.asset] ?? group.asset}</small></span>
                    </div>
                    <div><strong>{formatAmount(total)}</strong><small>≈ {formatAmount(fiat, 2)} USD</small></div>
                    <strong>{formatAmount(group.available)}</strong>
                    <strong>{formatAmount(group.frozen)}</strong>
                    <div className="asset-network-cell"><span>{group.rows.map((row) => row.label).join(' · ')}</span><small>{shortValue(first?.address ?? '')}</small></div>
                    <div className="asset-row-actions"><button onClick={() => selectAssetForDeposit(group.asset)}>充值</button><Link to="/trade">交易</Link></div>
                  </div>
                );
              })}
            </div>
          </section>

          <section className="unified-deposit-card" id="deposit">
            <div className="unified-deposit-head">
              <div><span>充值</span><h2>选择币种与网络</h2></div>
              <div className="deposit-progress"><i className="done">1</i><span>选择网络</span><b /><i className={selectedAddress ? 'done' : ''}>2</i><span>获取地址</span><b /><i>3</i><span>到账确认</span></div>
            </div>

            {!loggedIn ? (
              <div className="asset-login-empty deposit-login-empty">
                <ArrowDownToLine size={30} />
                <strong>登录后生成并查看四链托管充值地址</strong>
                <button onClick={() => signInWithSupabase()}>GitHub 授权登录</button>
              </div>
            ) : (
              <div className="unified-deposit-grid">
                <div className="deposit-config-panel">
                  <label>充值币种
                    <select value={`${selected.asset}:${selected.chain}:${selected.network}`} onChange={(event) => handleNetworkChange(event.target.value)}>
                      {filteredNetworks.map((network) => <option key={`${network.asset}-${network.network}`} value={`${network.asset}:${network.chain}:${network.network}`}>{network.label}</option>)}
                    </select>
                  </label>
                  <div className="deposit-network-picker">
                    <span>充值网络</span>
                    <div>{filteredNetworks.filter((network) => network.asset === selected.asset).map((network) => {
                      const active = network.chain === selected.chain && network.network === selected.network;
                      return <button className={active ? 'active' : ''} onClick={() => handleNetworkChange(`${network.asset}:${network.chain}:${network.network}`)} key={network.network}><Network size={15} /><span>{network.network.replaceAll('_', ' ')}</span>{active && <Check size={14} />}</button>;
                    })}</div>
                  </div>
                  <div className="deposit-address-box">
                    <span>{selected.label} 充值地址</span>
                    {initialLoading ? <LoadingSkeleton className="text address" /> : <strong>{selectedAddress || '等待钱包地址同步'}</strong>}
                    <button onClick={copyAddress} disabled={!selectedAddress}>{copied ? <Check size={16} /> : <Copy size={16} />}{copied ? '已复制' : '复制地址'}</button>
                  </div>
                  <div className="deposit-warning"><ShieldCheck size={17} /><span>仅向此地址转入 <strong>{selected.asset}</strong>，并确认网络为 <strong>{selected.network.replaceAll('_', ' ')}</strong>。当前为模拟交易测试网，不涉及真实资金。</span></div>
                </div>

                <div className="deposit-simulate-panel">
                  <div><span>教学工具</span><h3>模拟链上到账</h3><p>{status}</p></div>
                  <label>交易哈希<input value={txHash} onChange={(event) => setTxHash(event.target.value)} /></label>
                  <div className="deposit-form-pair">
                    <label>充值数量<input value={amount} onChange={(event) => setAmount(event.target.value)} inputMode="decimal" /></label>
                    <label>确认数<input value={confirmations} onChange={(event) => setConfirmations(event.target.value)} inputMode="numeric" /></label>
                  </div>
                  <button className="deposit-submit" onClick={handleDeposit} disabled={loading}>{loading ? '确认中…' : '模拟确认入账'}</button>
                </div>
              </div>
            )}
          </section>

          {loggedIn && (
            <section className="deposit-history-card" id="deposit-history">
              <div className="deposit-history-head"><div><span>资金记录</span><h2>最近充值</h2></div><strong>{selectedDeposits.length} 笔</strong></div>
              <div className="deposit-history-table deposit-history-labels"><span>币种 / 网络</span><span>数量</span><span>确认数</span><span>状态</span><span>Tx Hash</span></div>
              {initialLoading ? (
                <div className="deposit-history-skeleton" role="status" aria-label="正在加载充值记录">
                  {[1, 2, 3].map((row) => <LoadingSkeleton className="history-row" key={row} />)}
                </div>
              ) : selectedDeposits.length === 0 ? <div className="deposit-history-empty">暂无充值记录</div> : selectedDeposits.map((deposit) => (
                <div className="deposit-history-table" key={deposit.id}>
                  <div><strong>{deposit.asset}</strong><small>{deposit.network.replaceAll('_', ' ')}</small></div>
                  <strong>{deposit.amount}</strong>
                  <span>{deposit.confirmations}/{deposit.requiredConfirmations}</span>
                  <span className={`deposit-status ${deposit.status.toLowerCase()}`}>{statusLabel(deposit.status)}</span>
                  <code>{shortValue(deposit.txHash, 10, 8)}</code>
                </div>
              ))}
            </section>
          )}
        </div>
      </div>
    </GateShell>
  );
}
