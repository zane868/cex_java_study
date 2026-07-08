import { Search } from 'lucide-react';
import { Link } from 'umi';
import { AuthHeaderActions } from '@/components/AuthHeaderActions';
import { useGateAuth } from '@/hooks/useGateAuth';
import type { SessionUser } from '@/services/auth';
import '@/pages/trade-gate.css';
import '@/global.css';

export type GateNav = 'trade' | 'assets' | 'orders' | 'solana' | 'tron';

type GateShellProps = {
  activeNav: GateNav;
  children: React.ReactNode;
};

function totalAssetsLabel(loggedIn: boolean) {
  return loggedIn ? '47,683.25 USD' : '0.00 USD';
}

export function GateShell({ activeNav, children }: GateShellProps) {
  const { loggedIn, user, handleSignOut } = useGateAuth();

  return (
    <main className="gate-shell">
      <header className="gate-header">
        <Link className="gate-brand" to="/">
          <span className="gate-brand-mark">Y</span>
          <strong>油条 CEX</strong>
        </Link>
        <nav className="gate-nav">
          <Link className={activeNav === 'trade' ? 'active' : undefined} to="/trade">
            现货
          </Link>
          <Link className={activeNav === 'orders' ? 'active' : undefined} to="/orders">
            订单
          </Link>
          <Link className={activeNav === 'assets' ? 'active' : undefined} to="/assets">
            资产
          </Link>
          <Link className={activeNav === 'solana' ? 'active' : undefined} to="/solana">
            Solana
          </Link>
          <Link className={activeNav === 'tron' ? 'active' : undefined} to="/tron">
            Tron
          </Link>
          <Link to="/">首页</Link>
        </nav>
        <div className="gate-header-actions">
          <button className="icon-btn" aria-label="搜索">
            <Search size={16} />
          </button>
          <AuthHeaderActions
            loggedIn={loggedIn}
            user={user}
            onSignOut={handleSignOut}
            compact
            gateStyle
            totalAssets={totalAssetsLabel(loggedIn)}
          />
        </div>
      </header>
      {children}
    </main>
  );
}

export type { SessionUser };
