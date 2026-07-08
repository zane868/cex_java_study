import {
  ArrowRight,
  BookOpen,
  GraduationCap,
  Network,
  ShieldAlert,
  WalletCards,
} from 'lucide-react';
import { Link } from 'umi';
import { AuthHeaderActions } from '@/components/AuthHeaderActions';
import { currentUser, handleSupabaseCallback, isLoggedIn, signOut } from '@/services/auth';
import { useEffect, useState } from 'react';
import '../global.css';

const features = [
  {
    icon: <WalletCards size={22} />,
    title: '测试币托管钱包',
    text: '为 ETH、USDT、SOL、TRX 等测试网资产分配充值地址，体验 CEX 的入账、冻结、提现流程。',
  },
  {
    icon: <Network size={22} />,
    title: '撮合与行情推送',
    text: '单交易对撮合服务生成成交、深度和 ticker，再通过 WuKongIM 推送到前端。',
  },
  {
    icon: <BookOpen size={22} />,
    title: '学习真实链路',
    text: '把 OAuth、热钱包、资产账本、Kafka、PostgreSQL、行情推送串成完整教学样例。',
  },
];

export default function HomePage() {
  const [loggedIn, setLoggedIn] = useState(isLoggedIn());
  const [user, setUser] = useState(currentUser());

  useEffect(() => {
    handleSupabaseCallback();
    setLoggedIn(isLoggedIn());
    setUser(currentUser());
  }, []);

  const handleSignOut = () => {
    signOut();
    setLoggedIn(false);
    setUser(null);
  };

  return (
    <main className="home-shell">
      <header className="home-header">
        <Link className="home-logo" to="/">
          <img src="/youtiao-cex-mark.png" alt="油条 CEX" />
          <span className="home-logo-word">
            <strong>油条</strong>
            <em>cex</em>
          </span>
        </Link>
        <nav className="home-nav">
          <a href="#learn">学习目标</a>
          <a href="#flow">托管流程</a>
          <Link to="/trade">进入交易台</Link>
        </nav>
        <div className="home-auth">
          <AuthHeaderActions loggedIn={loggedIn} user={user} onSignOut={handleSignOut} compact />
        </div>
      </header>

      <section className="home-hero">
        <div className="hero-copy">
          <div className="testnet-banner">
            <ShieldAlert size={18} />
            <span>测试网网络 · 仅用于学习理解 · 不涉及真实资产交易</span>
          </div>
          <h1>用测试网资产理解一个中心化交易所如何工作</h1>
          <p>
            油条 CEX 是一个面向学习的测试网托管交易所应用。你可以用 Supabase GitHub 授权登录，
            获取 Sepolia、Solana Devnet、Tron Nile 测试网充值地址，托管 ETH、USDT、SOL、TRX 测试币，并体验现货撮合、余额冻结、
            行情推送和提现流程。
          </p>
          <div className="hero-actions">
            <Link className="hero-primary" to="/trade">
              进入测试网交易台
              <ArrowRight size={18} />
            </Link>
            <a className="hero-secondary" href="#flow">
              查看托管流程
            </a>
          </div>
          <div className="hero-footnote">
            <GraduationCap size={18} />
            <span>适合学习：热钱包、资产账本、撮合引擎、WebSocket 行情、OAuth 登录。</span>
          </div>
        </div>

        <div className="hero-terminal" aria-label="测试网托管资产概览">
          <div className="terminal-top">
            <span>Multi-chain testnet custody</span>
            <strong>ETH-USDT</strong>
          </div>
          <div className="terminal-balance">
            <span>托管测试资产</span>
            <strong>$47,683.25</strong>
            <em>非真实资产 · sandbox only</em>
          </div>
          <div className="terminal-grid">
            <div>
              <span>ETH</span>
              <strong>8.32000000</strong>
              <em>0x7A3...91e2</em>
            </div>
            <div>
              <span>USDT</span>
              <strong>12,480.00</strong>
              <em>0x9F1...D4c8</em>
            </div>
            <div>
              <span>冻结</span>
              <strong>$3,936.00</strong>
              <em>3 笔委托</em>
            </div>
            <div>
              <span>推送</span>
              <strong>WuKongIM</strong>
              <em>wss://im.zood.work/ws</em>
            </div>
          </div>
        </div>
      </section>

      <section className="learn-section" id="learn">
        <div className="section-heading">
          <span>Learning CEX</span>
          <h2>这不是交易产品，是一套测试网学习环境</h2>
        </div>
        <div className="feature-grid">
          {features.map((feature) => (
            <article className="feature-card" key={feature.title}>
              {feature.icon}
              <h3>{feature.title}</h3>
              <p>{feature.text}</p>
            </article>
          ))}
        </div>
      </section>

      <section className="flow-section" id="flow">
        <div className="section-heading">
          <span>Testnet Flow</span>
          <h2>从测试币充值到现货撮合的完整链路</h2>
        </div>
        <div className="flow-line">
          <div>
            <strong>1. OAuth 登录</strong>
            <span>Supabase GitHub 绑定学习账户</span>
          </div>
          <div>
            <strong>2. 分配地址</strong>
            <span>热钱包地址池分配 EVM / Solana / Tron Nile 地址</span>
          </div>
          <div>
            <strong>3. 链上确认</strong>
            <span>监听 ETH / USDT / SOL / TRX 测试币充值并入账</span>
          </div>
          <div>
            <strong>4. 下单冻结</strong>
            <span>订单进入撮合前先冻结可用余额</span>
          </div>
          <div>
            <strong>5. 撮合推送</strong>
            <span>成交、订单簿、资产变化实时推送</span>
          </div>
        </div>
      </section>
    </main>
  );
}
