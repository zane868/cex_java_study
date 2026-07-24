import { Bell, Search } from 'lucide-react';
import { Link } from 'umi';
import { AuthHeaderActions } from '@/components/AuthHeaderActions';
import { useGateAuth } from '@/hooks/useGateAuth';
import type { SessionUser } from '@/services/auth';
import '@/pages/trade-gate.css';
import '@/global.css';

export type GateNav = 'trade' | 'futures' | 'bridge' | 'assets' | 'orders' | 'solana' | 'tron';

type GateShellProps = {
  activeNav: GateNav;
  children: React.ReactNode;
};

export function GateShell({ activeNav, children }: GateShellProps) {
  const { loggedIn, user, handleSignOut } = useGateAuth();
  const isTradeWorkspace = activeNav === 'trade' || activeNav === 'futures';
  const isAssetWorkspace = activeNav === 'assets' || activeNav === 'solana' || activeNav === 'tron';

  return (
    <main className={`gate-shell${isTradeWorkspace ? ' gate-shell-trade' : ''}`}>
      {isTradeWorkspace && (
        <div className="bmtrade-announcement">
          模拟交易教学环境 · 行情参考 OKX 公共接口 · 页面资产不涉及真实资金
        </div>
      )}
      <header className="gate-header">
        <Link className="gate-brand" to="/">
          <img className="gate-brand-logo" src="/youtiao-cex-mark.png" alt="" />
          <strong>油条 <em>CEX</em></strong>
        </Link>
        <nav className="gate-nav">
          <Link className={activeNav === 'trade' ? 'active' : undefined} to="/trade">
            现货
          </Link>
          <Link className={activeNav === 'futures' ? 'active' : undefined} to="/futures">
            永续
          </Link>
          <Link className={activeNav === 'bridge' ? 'active' : undefined} to="/bridge">
            跨链
          </Link>
          <Link className={activeNav === 'orders' ? 'active' : undefined} to="/orders">
            订单
          </Link>
          <Link className={isAssetWorkspace ? 'active' : undefined} to="/assets">
            资产
          </Link>
        </nav>
        <div className="gate-header-actions">
          <button className="icon-btn" aria-label="搜索">
            <Search size={16} />
          </button>
          <button className="icon-btn" aria-label="通知">
            <Bell size={16} />
          </button>
          <AuthHeaderActions
            loggedIn={loggedIn}
            user={user}
            onSignOut={handleSignOut}
            compact
            gateStyle
          />
        </div>
      </header>
      {children}
    </main>
  );
}

export type { SessionUser };
