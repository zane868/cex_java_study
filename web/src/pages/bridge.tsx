import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  ArrowDown,
  ArrowLeftRight,
  CheckCircle2,
  Clock3,
  ExternalLink,
  Fuel,
  History,
  LockKeyhole,
  Network,
  RefreshCw,
  Route,
  ShieldCheck,
  WalletCards,
  Zap,
} from 'lucide-react';
import { GateShell } from '@/components/GateShell';
import { LoadingSkeleton } from '@/components/LoadingSkeleton';
import { useGateAuth } from '@/hooks/useGateAuth';
import {
  claimSepoliaTestTokens,
  fetchBridgeDeployments,
  fetchBridgeQuote,
  fetchBridgeRoutes,
  fetchBridgeTransfers,
  submitBridgeTransfer,
  type BridgeQuote,
  type BridgeRoute,
  type BridgeTransfer,
  type ProtocolDeployment,
} from '@/services/bridge';
import { fetchWalletOverview } from '@/services/assets';
import { signInWithSupabase } from '@/services/auth';

type BridgeNetwork = {
  key: string;
  chain: string;
  network: string;
  name: string;
  shortName: string;
  description: string;
  tone: string;
  nativeUnit: string;
};

const bridgeNetworks: BridgeNetwork[] = [
  {
    key: 'EVM:SEPOLIA',
    chain: 'EVM',
    network: 'SEPOLIA',
    name: 'Ethereum Sepolia',
    shortName: 'Ethereum',
    description: 'Sepolia 测试网',
    tone: 'ethereum',
    nativeUnit: 'wei',
  },
  {
    key: 'EVM:BASE_SEPOLIA',
    chain: 'EVM',
    network: 'BASE_SEPOLIA',
    name: 'Base Sepolia',
    shortName: 'Base',
    description: 'Base L2 测试网',
    tone: 'base',
    nativeUnit: 'wei',
  },
  {
    key: 'SOLANA:DEVNET',
    chain: 'SOLANA',
    network: 'DEVNET',
    name: 'Solana Devnet',
    shortName: 'Solana',
    description: 'Solana 开发网',
    tone: 'solana',
    nativeUnit: 'lamports',
  },
  {
    key: 'TRON:SHASTA',
    chain: 'TRON',
    network: 'SHASTA',
    name: 'Tron Shasta',
    shortName: 'Tron',
    description: 'LayerZero TRON 测试网',
    tone: 'tron',
    nativeUnit: 'SUN',
  },
];

const networkByKey = Object.fromEntries(bridgeNetworks.map((network) => [network.key, network]));

function routeKey(chain: string, network: string) {
  return `${chain}:${network}`;
}

function formatToken(value: number, maximumFractionDigits = 6) {
  if (!Number.isFinite(value)) {
    return '0.00';
  }
  return value.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits });
}

function shortTransferId(value: string) {
  return value.length > 22 ? `${value.slice(0, 12)}…${value.slice(-7)}` : value;
}

function bridgeStatus(status: BridgeTransfer['status']) {
  return {
    CREATED: '已创建',
    SOURCE_SUBMITTED: '源链已提交',
    SOURCE_CONFIRMED: '源链已确认',
    DVN_VERIFIED: 'DVN 已验证',
    DELIVERED: '目标链已送达',
    BLOCKED: '等待恢复',
    PROCESSING: '处理中',
    COMPLETED: '旧账本已完成',
    FAILED: '失败',
  }[status];
}

function nextClientTransferId() {
  const randomPart = typeof crypto !== 'undefined' && 'randomUUID' in crypto
    ? crypto.randomUUID()
    : `${Date.now()}-${Math.random().toString(16).slice(2)}`;
  return `web-bridge-${randomPart}`;
}

export default function BridgePage() {
  const { loggedIn } = useGateAuth();
  const [routes, setRoutes] = useState<BridgeRoute[]>([]);
  const [deployments, setDeployments] = useState<ProtocolDeployment[]>([]);
  const [transfers, setTransfers] = useState<BridgeTransfer[]>([]);
  const [quote, setQuote] = useState<BridgeQuote | null>(null);
  const [quoteLoading, setQuoteLoading] = useState(false);
  const [sourceKey, setSourceKey] = useState('EVM:SEPOLIA');
  const [destinationKey, setDestinationKey] = useState('EVM:BASE_SEPOLIA');
  const [amount, setAmount] = useState('10');
  const [loading, setLoading] = useState(false);
  const [faucetLoading, setFaucetLoading] = useState(false);
  const [quoteRevision, setQuoteRevision] = useState(0);
  const [initialLoading, setInitialLoading] = useState(loggedIn);
  const [notice, setNotice] = useState('选择源链、目标链和桥接数量');

  const source = networkByKey[sourceKey];
  const destination = networkByKey[destinationKey];
  const selectedRoute = useMemo(
    () => routes.find((route) =>
      route.sourceChain === source.chain
      && route.sourceNetwork === source.network
      && route.destinationChain === destination.chain
      && route.destinationNetwork === destination.network,
    ),
    [destination, routes, source],
  );
  const routeReady = selectedRoute?.status === 'ACTIVE';
  const allDeploymentsActive = deployments.length === 4
    && deployments.every((deployment) => deployment.status === 'ACTIVE');
  const sourceBalance = Number(quote?.sourceAvailable ?? 0);
  const numericAmount = Number(amount);
  const feeAmount = selectedRoute && Number.isFinite(numericAmount) && numericAmount > 0
    ? Math.ceil(
      (Number(selectedRoute.fixedFee) + numericAmount * Number(selectedRoute.feeRate)) * 1_000_000,
    ) / 1_000_000
    : 0;
  const receiveAmount = Number(quote?.receiveAmount ?? Math.max(0, numericAmount - feeAmount));
  const amountError = !Number.isFinite(numericAmount) || numericAmount <= 0
    ? '请输入有效数量'
    : selectedRoute && numericAmount < Number(selectedRoute.minimumAmount)
      ? `最低 ${formatToken(Number(selectedRoute.minimumAmount))} ytUSDT`
      : selectedRoute && numericAmount > Number(selectedRoute.maximumAmount)
        ? `最高 ${formatToken(Number(selectedRoute.maximumAmount))} ytUSDT`
        : quote && numericAmount > sourceBalance
          ? '源链链上 ytUSDT 余额不足'
          : !routeReady
            ? '该 LayerZero 路由尚未完成部署与 wiring'
            : '';

  const refresh = useCallback(async (silent = false) => {
    if (!loggedIn) {
      return;
    }
    if (!silent) {
      setInitialLoading(true);
    }
    try {
      const [routeRows, deploymentRows, transferRows] = await Promise.all([
        fetchBridgeRoutes(),
        fetchBridgeDeployments(),
        fetchBridgeTransfers(),
        fetchWalletOverview(),
      ]);
      setRoutes(routeRows);
      setDeployments(deploymentRows);
      setTransfers(transferRows);
      if (!silent) {
        setNotice('LayerZero 部署与链上消息状态已同步');
      }
    } catch (error) {
      if (!silent) {
        setNotice(`同步失败：${error instanceof Error ? error.message : 'unknown error'}`);
      }
    } finally {
      if (!silent) {
        setInitialLoading(false);
      }
    }
  }, [loggedIn]);

  useEffect(() => {
    if (loggedIn) {
      void refresh();
    }
  }, [loggedIn, refresh]);

  useEffect(() => {
    if (!loggedIn || !routeReady || !Number.isFinite(numericAmount) || numericAmount <= 0) {
      setQuote(null);
      return undefined;
    }
    let cancelled = false;
    const timer = window.setTimeout(() => {
      setQuoteLoading(true);
      void fetchBridgeQuote({
        clientTransferId: `web-quote-${Date.now()}`,
        asset: 'YTUSDT',
        sourceChain: source.chain,
        sourceNetwork: source.network,
        destinationChain: destination.chain,
        destinationNetwork: destination.network,
        amount: numericAmount,
      }).then((nextQuote) => {
        if (!cancelled) {
          setQuote(nextQuote);
          setNotice('已读取源链余额与 LayerZero 原生 Gas 报价');
        }
      }).catch((error) => {
        if (!cancelled) {
          setQuote(null);
          setNotice(`链上报价失败：${error instanceof Error ? error.message : 'unknown error'}`);
        }
      }).finally(() => {
        if (!cancelled) {
          setQuoteLoading(false);
        }
      });
    }, 600);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [
    destination.chain,
    destination.network,
    loggedIn,
    numericAmount,
    routeReady,
    quoteRevision,
    source.chain,
    source.network,
  ]);

  useEffect(() => {
    if (!loggedIn) {
      return undefined;
    }
    const timer = window.setInterval(() => {
      if (document.visibilityState === 'visible') {
        void refresh(true);
      }
    }, 15_000);
    return () => window.clearInterval(timer);
  }, [loggedIn, refresh]);

  const swapNetworks = () => {
    setSourceKey(destinationKey);
    setDestinationKey(sourceKey);
    setNotice('源链与目标链已互换');
  };

  const selectSource = (key: string) => {
    setSourceKey(key);
    if (key === destinationKey) {
      setDestinationKey(bridgeNetworks.find((network) => network.key !== key)?.key ?? 'EVM:BASE_SEPOLIA');
    }
  };

  const selectDestination = (key: string) => {
    setDestinationKey(key);
    if (key === sourceKey) {
      setSourceKey(bridgeNetworks.find((network) => network.key !== key)?.key ?? 'EVM:SEPOLIA');
    }
  };

  const useMaximumBalance = () => {
    setAmount(sourceBalance > 0 ? sourceBalance.toFixed(6).replace(/\.?0+$/, '') : '0');
  };

  const handleBridge = async () => {
    if (!routeReady || !quote || amountError) {
      setNotice(amountError || '当前跨链路由不可用');
      return;
    }
    setLoading(true);
    setNotice('正在用托管热钱包签名源链 OFT 交易…');
    try {
      const transfer = await submitBridgeTransfer({
        clientTransferId: nextClientTransferId(),
        asset: 'YTUSDT',
        sourceChain: source.chain,
        sourceNetwork: source.network,
        destinationChain: destination.chain,
        destinationNetwork: destination.network,
        amount: numericAmount,
      });
      setNotice(`源链交易已提交；等待 DVN 验证与 ${destination.shortName} 执行`);
      await refresh(true);
    } catch (error) {
      setNotice(`跨链失败：${error instanceof Error ? error.message : 'unknown error'}`);
    } finally {
      setLoading(false);
    }
  };

  const handleFaucet = async () => {
    setFaucetLoading(true);
    setNotice('正在提交 Sepolia ytUSDT 测试币领取交易…');
    try {
      const claim = await claimSepoliaTestTokens();
      setNotice(`已提交 ${formatToken(Number(claim.amount))} ytUSDT 领取交易，等待 Sepolia 确认`);
      setQuoteRevision((value) => value + 1);
    } catch (error) {
      setNotice(`领取失败：${error instanceof Error ? error.message : 'unknown error'}`);
    } finally {
      setFaucetLoading(false);
    }
  };

  return (
    <GateShell activeNav="bridge">
      <div className="bridge-page">
        <header className="bridge-hero">
          <div>
            <span><ArrowLeftRight size={16} /> LAYERZERO V2 · ONCHAIN</span>
            <h1>四链链上 OFT 跨链桥</h1>
            <p>通过 LayerZero V2 在 Ethereum、Base、Solana 与 Tron 测试网转移 ytUSDT。</p>
          </div>
          <div className={`bridge-live-status${allDeploymentsActive ? '' : ' pending'}`}>
            <i />
            <strong>{allDeploymentsActive ? 'LayerZero 路由在线' : '协议部署中'}</strong>
            <small>{allDeploymentsActive ? '四链链上结算' : `${deployments.filter((item) => item.status === 'ACTIVE').length}/4 链已激活`}</small>
          </div>
        </header>

        <section className="bridge-workspace">
          <div className="bridge-form-card">
            <div className="bridge-card-title">
              <div><span>跨链转账</span><h2>选择桥接路径</h2></div>
              <button onClick={() => void refresh()} disabled={!loggedIn || initialLoading} aria-label="刷新跨链数据">
                <RefreshCw size={17} className={initialLoading ? 'spinning' : ''} />
              </button>
            </div>

            {!loggedIn ? (
              <div className="bridge-login">
                <WalletCards size={34} />
                <strong>登录后使用 LayerZero 测试网桥</strong>
                <p>协议消息在链上执行；交易由平台托管热钱包代签。</p>
                <button onClick={() => signInWithSupabase()}>GitHub 授权登录</button>
              </div>
            ) : initialLoading ? (
              <div className="bridge-form-skeleton" role="status" aria-label="正在加载跨链路由">
                <LoadingSkeleton className="text medium" />
                <LoadingSkeleton className="bridge-network-skeleton" />
                <LoadingSkeleton className="bridge-amount-skeleton" />
                <LoadingSkeleton className="bridge-network-skeleton" />
              </div>
            ) : (
              <>
                <div className="bridge-network-section">
                  <label>从</label>
                  <div className="bridge-network-grid">
                    {bridgeNetworks.map((network) => (
                      <button
                        className={`bridge-network-option ${network.tone}${sourceKey === network.key ? ' active' : ''}`}
                        key={network.key}
                        onClick={() => selectSource(network.key)}
                      >
                        <i>{network.shortName.slice(0, 1)}</i>
                        <span><strong>{network.shortName}</strong><small>{network.description}</small></span>
                        {sourceKey === network.key && <CheckCircle2 size={16} />}
                      </button>
                    ))}
                  </div>
                </div>

                <div className="bridge-amount-box">
                  <div>
                    <span>发送数量</span>
                    <small>{quoteLoading ? '正在读取链上余额…' : `链上可用 ${formatToken(sourceBalance)} ytUSDT`}</small>
                  </div>
                  <label>
                    <input
                      value={amount}
                      onChange={(event) => setAmount(event.target.value)}
                      inputMode="decimal"
                      aria-label="跨链数量"
                    />
                    <strong>ytUSDT</strong>
                    <button type="button" onClick={useMaximumBalance}>MAX</button>
                  </label>
                  {amountError && <p role="alert">{amountError}</p>}
                  {sourceKey === 'EVM:SEPOLIA' && routeReady && sourceBalance === 0 && (
                    <button
                      className="bridge-faucet"
                      type="button"
                      onClick={handleFaucet}
                      disabled={faucetLoading}
                    >
                      {faucetLoading ? '正在领取…' : '领取 1,000 ytUSDT 测试币'}
                    </button>
                  )}
                </div>

                <div className="bridge-swap-row">
                  <button onClick={swapNetworks} aria-label="互换源链和目标链"><ArrowDown size={18} /></button>
                </div>

                <div className="bridge-network-section destination">
                  <label>到</label>
                  <div className="bridge-network-grid">
                    {bridgeNetworks.map((network) => (
                      <button
                        className={`bridge-network-option ${network.tone}${destinationKey === network.key ? ' active' : ''}`}
                        key={network.key}
                        onClick={() => selectDestination(network.key)}
                      >
                        <i>{network.shortName.slice(0, 1)}</i>
                        <span><strong>{network.shortName}</strong><small>{network.description}</small></span>
                        {destinationKey === network.key && <CheckCircle2 size={16} />}
                      </button>
                    ))}
                  </div>
                </div>

                <div className="bridge-quote">
                  <div><span>预计到账</span><strong>{formatToken(receiveAmount)} ytUSDT</strong></div>
                  <div>
                    <span><Fuel size={14} />LayerZero 原生 Gas</span>
                    <em>{quote?.protocolFeeNative ?? '--'} {source.nativeUnit}</em>
                  </div>
                  <div><span><Clock3 size={14} />预计时间</span><em>≈ {selectedRoute?.estimatedSeconds ?? '--'} 秒</em></div>
                </div>

                <button
                  className="bridge-submit"
                  onClick={handleBridge}
                  disabled={loading || quoteLoading || !routeReady || !quote || Boolean(amountError)}
                >
                  {loading ? '正在提交源链交易…' : `通过 LayerZero 跨链至 ${destination.shortName}`}
                </button>
                <p className="bridge-form-notice">{notice}</p>
              </>
            )}
          </div>

          <aside className="bridge-info-panel">
            <div className="bridge-route-visual">
              <div className={`bridge-chain-node ${source.tone}`}><i>{source.shortName.slice(0, 1)}</i><span>{source.shortName}</span></div>
              <div className="bridge-route-line"><i /><Route size={22} /><i /></div>
              <div className={`bridge-chain-node ${destination.tone}`}><i>{destination.shortName.slice(0, 1)}</i><span>{destination.shortName}</span></div>
            </div>
            <div className="bridge-info-copy">
              <span>PROTOCOL SECURITY</span>
              <h2>LayerZero V2 OFT</h2>
              <p>源链销毁、DVN 验证和目标链铸造都在链上发生；后台只跟踪状态，不会伪造目标链到账。</p>
            </div>
            <ul>
              <li><LockKeyhole size={17} /><span><strong>幂等提交</strong><small>相同客户端 ID 不会重复发送交易</small></span></li>
              <li><ShieldCheck size={17} /><span><strong>DVN 验证</strong><small>验证成功后才进入目标链执行</small></span></li>
              <li><Network size={17} /><span><strong>四链 EID</strong><small>40161 · 40245 · 40168 · 40420</small></span></li>
              <li><Zap size={17} /><span><strong>链上可核验</strong><small>源交易、GUID 与目标交易均可追踪</small></span></li>
            </ul>
            <div className="bridge-risk-note">
              <ShieldCheck size={17} />
              <span>ytUSDT 是项目测试币，不是 Tether USDT。三条非 Tron 路径采用 LayerZero Labs + P2P 双 DVN；Tron Testnet 当前只有单 DVN，且签名钱包仍由平台托管，禁止存入真实资金。</span>
            </div>
          </aside>
        </section>

        <section className="bridge-history">
          <div className="bridge-history-head">
            <div><span><History size={15} />BRIDGE ACTIVITY</span><h2>跨链记录</h2></div>
            <strong>{transfers.length} 笔</strong>
          </div>
          <div className="bridge-history-table labels">
            <span>时间</span><span>路径</span><span>发送</span><span>费用</span><span>到账</span><span>状态</span><span>订单号</span>
          </div>
          {!loggedIn ? (
            <div className="bridge-history-empty">登录后查看跨链记录</div>
          ) : initialLoading ? (
            <div className="bridge-history-loading">{[1, 2, 3].map((row) => <LoadingSkeleton className="history-row" key={row} />)}</div>
          ) : transfers.length === 0 ? (
            <div className="bridge-history-empty"><ArrowLeftRight size={24} />暂无跨链记录</div>
          ) : transfers.map((transfer) => {
            const sourceNetwork = networkByKey[routeKey(transfer.sourceChain, transfer.sourceNetwork)];
            const destinationNetwork = networkByKey[routeKey(transfer.destinationChain, transfer.destinationNetwork)];
            return (
              <div className="bridge-history-table row" key={transfer.transferId}>
                <span>{new Date(transfer.createdAt).toLocaleString('zh-CN', { hour12: false })}</span>
                <strong>{sourceNetwork?.shortName ?? transfer.sourceNetwork}<ArrowLeftRight size={13} />{destinationNetwork?.shortName ?? transfer.destinationNetwork}</strong>
                <span>{formatToken(Number(transfer.amount))} {transfer.asset === 'YTUSDT' ? 'ytUSDT' : 'USDT'}</span>
                <span>{transfer.protocolFeeNative ? `${transfer.protocolFeeNative} ${sourceNetwork?.nativeUnit ?? 'native'}` : `${formatToken(Number(transfer.feeAmount))} ${transfer.asset === 'YTUSDT' ? 'ytUSDT' : 'USDT'}`}</span>
                <strong>{formatToken(Number(transfer.receiveAmount))} {transfer.asset === 'YTUSDT' ? 'ytUSDT' : 'USDT'}</strong>
                <span className={`bridge-transfer-status ${transfer.status.toLowerCase()}`}>{bridgeStatus(transfer.status)}</span>
                {transfer.sourceTransactionHash ? (
                  <a
                    className="bridge-tx-link"
                    href={`https://testnet.layerzeroscan.com/tx/${transfer.sourceTransactionHash}`}
                    target="_blank"
                    rel="noreferrer"
                    title={transfer.sourceTransactionHash}
                  >
                    {shortTransferId(transfer.sourceTransactionHash)} <ExternalLink size={12} />
                  </a>
                ) : <code title={transfer.transferId}>{shortTransferId(transfer.transferId)}</code>}
              </div>
            );
          })}
        </section>
      </div>
    </GateShell>
  );
}
