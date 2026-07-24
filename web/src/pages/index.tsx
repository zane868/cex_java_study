import {
  ArrowRight,
  ArrowUpRight,
  Bell,
  CheckCircle2,
  ChevronDown,
  CircleDollarSign,
  Coins,
  Download,
  Globe2,
  GraduationCap,
  Headphones,
  LineChart,
  LockKeyhole,
  Network,
  Search,
  ShieldCheck,
  Smartphone,
  Sparkles,
  WalletCards,
  Zap,
} from 'lucide-react';
import { Link } from 'umi';
import { AuthHeaderActions } from '@/components/AuthHeaderActions';
import { currentUser, handleSupabaseCallback, isLoggedIn, signOut } from '@/services/auth';
import { fetchPublicMarketTickers, type PublicMarketTicker } from '@/services/market';
import { useEffect, useMemo, useState } from 'react';
import '../global.css';
import './home-bitmart.css';

type MarketTab = '热门' | '涨幅榜' | '新币榜';
type MarketDefinition = { symbol: string; name: string };

const marketGroups: Record<MarketTab, MarketDefinition[]> = {
  热门: [
    { symbol: 'BTC', name: 'Bitcoin' },
    { symbol: 'ETH', name: 'Ethereum' },
    { symbol: 'SOL', name: 'Solana' },
    { symbol: 'TRX', name: 'TRON' },
  ],
  涨幅榜: [
    { symbol: 'ARB', name: 'Arbitrum' },
    { symbol: 'OP', name: 'Optimism' },
    { symbol: 'SUI', name: 'Sui' },
    { symbol: 'AVAX', name: 'Avalanche' },
  ],
  新币榜: [
    { symbol: 'HYPE', name: 'Hyperliquid' },
    { symbol: 'ENA', name: 'Ethena' },
    { symbol: 'WIF', name: 'dogwifhat' },
    { symbol: 'JUP', name: 'Jupiter' },
  ],
};

const homeMarketSymbols = Array.from(new Set(
  Object.values(marketGroups).flatMap((group) => group.map(({ symbol }) => `${symbol}-USDT`)),
));

function formatMarketPrice(price: number): string {
  const fractionDigits = price >= 1_000 ? 2 : price >= 1 ? 4 : price >= 0.1 ? 5 : 6;
  return price.toLocaleString('en-US', {
    minimumFractionDigits: price >= 1_000 ? 2 : 0,
    maximumFractionDigits: fractionDigits,
  });
}

function formatMarketChange(changePercent: number): string {
  return `${changePercent >= 0 ? '+' : ''}${changePercent.toFixed(2)}%`;
}

const products = [
  {
    icon: LineChart,
    eyebrow: 'SPOT',
    title: '现货交易',
    text: '体验限价、市价委托与实时订单簿，理解订单如何进入撮合引擎。',
    link: '/trade',
    tone: 'violet',
  },
  {
    icon: WalletCards,
    eyebrow: 'CUSTODY',
    title: '多链托管钱包',
    text: '统一管理 Sepolia、Solana Devnet 与 Tron Nile 测试网资产。',
    link: '/assets',
    tone: 'amber',
  },
  {
    icon: Network,
    eyebrow: 'ENGINE',
    title: '实时撮合链路',
    text: '订单、成交、行情与资产变化通过完整后端链路实时同步。',
    link: '/trade#matching',
    tone: 'cyan',
  },
];

const networkAssets = [
  { symbol: 'ETH', network: 'Sepolia', balance: '8.3200' },
  { symbol: 'USDT', network: 'Sepolia', balance: '12,480.00' },
  { symbol: 'SOL', network: 'Devnet', balance: '126.80' },
  { symbol: 'TRX', network: 'Nile', balance: '24,600.00' },
];

const coinLogos: Record<string, string> = {
  BTC: '/coins/btc.png',
  ETH: '/coins/eth.png',
  SOL: '/coins/sol.png',
  TRX: '/coins/trx.png',
  USDT: '/coins/usdt.png',
};

export default function HomePage() {
  const [loggedIn, setLoggedIn] = useState(isLoggedIn());
  const [user, setUser] = useState(currentUser());
  const [marketTab, setMarketTab] = useState<MarketTab>('热门');
  const [query, setQuery] = useState('');
  const [marketTickers, setMarketTickers] = useState<Record<string, PublicMarketTicker>>({});
  const [marketError, setMarketError] = useState(false);

  useEffect(() => {
    handleSupabaseCallback();
    setLoggedIn(isLoggedIn());
    setUser(currentUser());
  }, []);

  useEffect(() => {
    let disposed = false;
    let controller: AbortController | null = null;

    const refresh = async () => {
      controller?.abort();
      controller = new AbortController();
      try {
        const tickers = await fetchPublicMarketTickers(homeMarketSymbols, controller.signal);
        if (disposed) return;
        setMarketTickers(Object.fromEntries(tickers.map((ticker) => [ticker.symbol, ticker])));
        setMarketError(false);
      } catch (error) {
        if (disposed || (error instanceof DOMException && error.name === 'AbortError')) return;
        setMarketError(true);
      }
    };

    const refreshWhenVisible = () => {
      if (document.visibilityState === 'visible') void refresh();
    };

    void refresh();
    const refreshTimer = window.setInterval(refreshWhenVisible, 5_000);
    document.addEventListener('visibilitychange', refreshWhenVisible);
    return () => {
      disposed = true;
      controller?.abort();
      window.clearInterval(refreshTimer);
      document.removeEventListener('visibilitychange', refreshWhenVisible);
    };
  }, []);

  const handleSignOut = () => {
    signOut();
    setLoggedIn(false);
    setUser(null);
  };

  const markets = useMemo(() => {
    const normalized = query.trim().toLowerCase();
    const liveMarkets = marketGroups[marketTab].map((item) => {
      const ticker = marketTickers[`${item.symbol}-USDT`];
      return {
        ...item,
        price: ticker ? formatMarketPrice(ticker.lastPrice) : '--',
        change: ticker ? formatMarketChange(ticker.changePercent) : '--',
        positive: (ticker?.changePercent ?? 0) >= 0,
        changePercent: ticker?.changePercent ?? Number.NEGATIVE_INFINITY,
      };
    });
    const rankedMarkets = marketTab === '涨幅榜'
      ? liveMarkets.sort((left, right) => right.changePercent - left.changePercent)
      : liveMarkets;
    if (!normalized) return rankedMarkets;
    return rankedMarkets.filter((item) =>
      `${item.symbol} ${item.name}`.toLowerCase().includes(normalized),
    );
  }, [marketTab, marketTickers, query]);

  return (
    <main className="bm-home-shell">
      <div className="bm-risk-strip">
        <ShieldCheck size={14} />
        <span>TESTNET 教学环境</span>
        <i />
        <span>行情参考真实公开数据，资产与交易均为测试环境，不涉及真实资金</span>
      </div>

      <header className="bm-header">
        <div className="bm-header-inner">
          <Link className="bm-brand" to="/" aria-label="油条 CEX 首页">
            <img src="/youtiao-cex-mark.png" alt="" />
            <strong>油条</strong>
            <em>CEX</em>
          </Link>
          <nav className="bm-nav" aria-label="主导航">
            <Link to="/trade">买币</Link>
            <Link to="/trade">行情</Link>
            <Link to="/trade" className="bm-nav-featured">交易</Link>
            <Link to="/orders">订单</Link>
            <Link to="/assets">资产</Link>
            <a href="#products">探索 <ChevronDown size={13} /></a>
          </nav>
          <div className="bm-header-tools">
            <label className="bm-header-search">
              <Search size={17} />
              <input value={query} onChange={(event) => setQuery(event.target.value)} placeholder="搜索币种" aria-label="搜索币种" />
            </label>
            <button className="bm-tool-button" aria-label="通知"><Bell size={18} /></button>
            <AuthHeaderActions loggedIn={loggedIn} user={user} onSignOut={handleSignOut} compact />
            <Link className="bm-register" to="/trade">开始交易</Link>
          </div>
        </div>
      </header>

      <section className="bm-hero">
        <div className="bm-hero-copy">
          <div className="bm-kicker"><Sparkles size={16} /> 从测试网开始理解真实交易链路</div>
          <h1>发现机会，<br /><span>掌握每一次撮合</span></h1>
          <p>一个可登录、可充值、可下单的多链 CEX 教学沙盒。把钱包托管、资产账本、订单簿和实时行情放在同一个体验里。</p>
          <div className="bm-hero-actions">
            <Link className="bm-primary-cta" to="/trade">进入现货交易 <ArrowRight size={18} /></Link>
            <Link className="bm-secondary-cta" to="/assets">查看测试网资产</Link>
          </div>
          <div className="bm-trust-row">
            <span><CheckCircle2 size={15} /> 四条测试网络</span>
            <span><CheckCircle2 size={15} /> 实时订单簿</span>
            <span><CheckCircle2 size={15} /> GitHub 安全登录</span>
          </div>
        </div>

        <div className="bm-market-card" aria-label="市场行情">
          <div className="bm-market-card-head">
            <div>
              {(Object.keys(marketGroups) as MarketTab[]).map((tab) => (
                <button className={marketTab === tab ? 'active' : ''} key={tab} onClick={() => setMarketTab(tab)}>{tab}</button>
              ))}
            </div>
            <Link to="/trade">全部行情 <ArrowUpRight size={14} /></Link>
          </div>
          <div className="bm-market-table-head"><span>交易对</span><span>最新价</span><span>24h 涨跌</span></div>
          <div className="bm-market-list">
            {markets.length > 0 ? markets.map((item) => (
              <Link className="bm-market-row" to="/trade" key={item.symbol}>
                <span className="bm-coin">
                  {coinLogos[item.symbol]
                    ? <img src={coinLogos[item.symbol]} alt={`${item.symbol} logo`} />
                    : <i>{item.symbol.slice(0, 1)}</i>}
                  <strong>{item.symbol}<small>/ USDT</small></strong>
                  <em>{item.name}</em>
                </span>
                <span className="bm-market-price">{item.price}</span>
                <span className={item.positive ? 'positive' : 'negative'}>{item.change}</span>
              </Link>
            )) : <div className="bm-market-empty">未找到相关币种</div>}
          </div>
          <div className="bm-market-note">
            <Zap size={14} />
            {marketError ? 'OKX 行情暂时不可用，正在自动重试' : '实时行情来自 OKX 现货公开接口 · 每 5 秒刷新'}
          </div>
        </div>
      </section>

      <section className="bm-stat-band" aria-label="平台能力">
        <div><strong>4</strong><span>支持测试网络</span></div>
        <div><strong>4</strong><span>核心测试资产</span></div>
        <div><strong>5s</strong><span>行情轮询间隔</span></div>
        <div><strong>7 × 24</strong><span>本地学习环境</span></div>
      </section>

      <section className="bm-section bm-products" id="products">
        <div className="bm-section-head">
          <div><span>EXPLORE PRODUCTS</span><h2>一站式理解 CEX 的核心模块</h2></div>
          <p>从资产进入平台，到委托撮合，再到成交与余额变化，每一环都能实际操作。</p>
        </div>
        <div className="bm-product-grid">
          {products.map(({ icon: Icon, ...product }) => (
            <Link className={`bm-product-card ${product.tone}`} to={product.link} key={product.title}>
              <span className="bm-product-icon"><Icon size={25} /></span>
              <small>{product.eyebrow}</small>
              <h3>{product.title}</h3>
              <p>{product.text}</p>
              <strong>立即体验 <ArrowRight size={16} /></strong>
            </Link>
          ))}
        </div>
      </section>

      <section className="bm-section bm-portfolio-section">
        <div className="bm-portfolio-copy">
          <span className="bm-section-label">MULTI-CHAIN CUSTODY</span>
          <h2>多链资产，<br />在一个账户内清晰管理</h2>
          <p>为每位学习账户分配独立充值地址，监听链上确认并写入资产账本。充值、可用、冻结和提现状态始终可追踪。</p>
          <div className="bm-capabilities">
            <span><LockKeyhole size={18} /><strong>托管地址</strong><em>独立分配与加密存储</em></span>
            <span><CircleDollarSign size={18} /><strong>资产账本</strong><em>可用与冻结余额分离</em></span>
            <span><Zap size={18} /><strong>实时推送</strong><em>订单与余额即时同步</em></span>
            <span><GraduationCap size={18} /><strong>教学可观测</strong><em>完整链路便于理解</em></span>
          </div>
          <Link className="bm-text-link" to="/assets">进入资产中心 <ArrowRight size={17} /></Link>
        </div>
        <div className="bm-portfolio-card">
          <div className="bm-portfolio-top">
            <div><span>测试资产估值</span><strong>$47,683.25</strong><em>≈ 0.4046 BTC</em></div>
            <div className="bm-live-pill"><i /> 资产服务在线</div>
          </div>
          <div className="bm-portfolio-chart" aria-hidden="true">
            <div className="bm-chart-label"><span>近 7 日资产变化</span><strong>+8.62%</strong></div>
            <div className="bm-bars">{[31, 42, 35, 53, 48, 66, 61, 76, 70, 88, 82, 94].map((height, index) => <i key={index} style={{ height: `${height}%` }} />)}</div>
          </div>
          <div className="bm-asset-list">
            {networkAssets.map((asset) => (
              <Link to="/assets" key={asset.symbol}>
                <img className="bm-asset-symbol" src={coinLogos[asset.symbol]} alt={`${asset.symbol} logo`} />
                <span><strong>{asset.symbol}</strong><em>{asset.network}</em></span>
                <span><strong>{asset.balance}</strong><em>可用余额</em></span>
              </Link>
            ))}
          </div>
        </div>
      </section>

      <section className="bm-section bm-start-section">
        <div className="bm-section-head centered"><div><span>GET STARTED</span><h2>三步开启你的 CEX 学习之旅</h2></div></div>
        <div className="bm-step-grid">
          <article><i>01</i><span><Globe2 size={23} /></span><h3>GitHub 授权登录</h3><p>通过 Supabase OAuth 创建学习账户，无需保存额外密码。</p></article>
          <article><i>02</i><span><Coins size={23} /></span><h3>领取并充值测试币</h3><p>获取测试网资产，并发送到系统分配的多链托管地址。</p></article>
          <article><i>03</i><span><LineChart size={23} /></span><h3>下单并观察撮合</h3><p>在交易台查看深度、挂出委托，观察成交与余额变化。</p></article>
        </div>
      </section>

      <section className="bm-section bm-security-section">
        <div className="bm-security-visual">
          <div className="bm-shield-orbit"><span><ShieldCheck size={66} /></span><i /><i /><i /></div>
          <div className="bm-security-card one"><LockKeyhole size={18} /><span>私钥加密</span><strong>AES-256</strong></div>
          <div className="bm-security-card two"><Network size={18} /><span>网络隔离</span><strong>Testnet</strong></div>
          <div className="bm-security-card three"><Zap size={18} /><span>事件推送</span><strong>Realtime</strong></div>
        </div>
        <div className="bm-security-copy">
          <span className="bm-section-label">SECURITY BY DESIGN</span>
          <h2>安全不是装饰，<br />而是每个环节的默认设置</h2>
          <p>身份验证、地址分配、私钥加密、余额冻结和链上确认被拆成清晰的服务边界，既接近真实系统，也便于学习与调试。</p>
          <ul>
            <li><ShieldCheck size={17} /><span><strong>OAuth 身份边界</strong> — API 请求携带并校验 Supabase JWT</span></li>
            <li><ShieldCheck size={17} /><span><strong>冷热逻辑分离</strong> — 托管地址、充值扫描与资产账本职责清晰</span></li>
            <li><ShieldCheck size={17} /><span><strong>交易前冻结</strong> — 下单前检查并冻结余额，避免重复使用</span></li>
          </ul>
        </div>
      </section>

      <section className="bm-app-banner">
        <div>
          <span><Smartphone size={18} /> RESPONSIVE TRADING</span>
          <h2>随时随地，查看行情与资产</h2>
          <p>桌面端专注交易，移动端快速查看。一个账户，统一体验。</p>
        </div>
        <div className="bm-app-actions">
          <Link to="/trade"><LineChart size={18} /> 打开交易台</Link>
          <Link to="/assets"><Download size={18} /> 资产中心</Link>
        </div>
      </section>

      <footer className="bm-footer">
        <div className="bm-footer-main">
          <div className="bm-footer-brand">
            <Link className="bm-brand" to="/"><img src="/youtiao-cex-mark.png" alt="" /><strong>油条</strong><em>CEX</em></Link>
            <p>面向开发者与学习者的测试网数字资产交易平台。</p>
            <span><Headphones size={16} /> 学习环境 · 仅供技术演示</span>
          </div>
          <div><strong>交易</strong><Link to="/trade">现货交易</Link><Link to="/orders">当前委托</Link><Link to="/trade#matching">订单簿</Link></div>
          <div><strong>资产</strong><Link to="/assets">资产总览</Link><Link to="/assets#deposit">充值</Link><Link to="/assets">提现</Link></div>
          <div><strong>网络</strong><Link to="/assets">Sepolia</Link><Link to="/assets">Solana Devnet</Link><Link to="/assets">Tron Nile</Link></div>
          <div><strong>学习</strong><a href="#products">系统模块</a><a href="#products">撮合链路</a><Link to="/trade">开始体验</Link></div>
        </div>
        <div className="bm-footer-bottom"><span>© 2026 油条 CEX · Testnet Sandbox</span><span>风险提示：请勿向测试地址发送任何真实资产。</span></div>
      </footer>
    </main>
  );
}
