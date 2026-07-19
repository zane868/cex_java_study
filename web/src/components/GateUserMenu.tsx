import { Link } from 'umi';
import {
  BadgeCheck,
  ChevronDown,
  Copy,
  Gift,
  LogOut,
  ShieldCheck,
  Ticket,
  UserRound,
} from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { signInWithSupabase, type SessionUser, userDisplayId, userInitial } from '@/services/auth';
import { fetchWalletValuation } from '@/services/assets';

type GateUserMenuProps = {
  user: SessionUser;
  onSignOut: () => void;
  totalAssets?: string;
  volume30d?: string;
};

const menuItems = [
  { id: 'overview', label: '总览', icon: UserRound },
  { id: 'verify', label: '认证', icon: BadgeCheck, badge: '!' },
  { id: 'vip', label: 'VIP 特权', icon: Ticket, tag: 'VIP 0' },
  { id: 'security', label: '安全中心', icon: ShieldCheck },
  { id: 'coupon', label: '卡券中心', icon: Ticket },
  { id: 'reward', label: '福利中心', icon: Gift, emoji: '🔥' },
] as const;

export function GateUserMenu({
  user,
  onSignOut,
  totalAssets = '0.00 USD',
  volume30d = '0 USD',
}: GateUserMenuProps) {
  const [open, setOpen] = useState(false);
  const [copied, setCopied] = useState(false);
  const [assetLabel, setAssetLabel] = useState(totalAssets);
  const [volumeLabel, setVolumeLabel] = useState(volume30d);
  const [assetLoading, setAssetLoading] = useState(false);
  const [notice, setNotice] = useState('');
  const rootRef = useRef<HTMLDivElement>(null);
  const uid = userDisplayId(user.id);

  useEffect(() => {
    const handleClick = (event: MouseEvent) => {
      if (!rootRef.current?.contains(event.target as Node)) {
        setOpen(false);
      }
    };
    document.addEventListener('mousedown', handleClick);
    return () => document.removeEventListener('mousedown', handleClick);
  }, []);

  useEffect(() => {
    if (!open) {
      return undefined;
    }
    let active = true;
    setAssetLoading(true);
    fetchWalletValuation()
      .then(({ totalUsd, wallet }) => {
        if (active) {
          setAssetLabel(`${totalUsd.toLocaleString(undefined, {
            minimumFractionDigits: 2,
            maximumFractionDigits: 2,
          })} USD`);
          const volume = Number(wallet.volume30dUsd);
          setVolumeLabel(`${(Number.isFinite(volume) ? volume : 0).toLocaleString(undefined, {
            minimumFractionDigits: 2,
            maximumFractionDigits: 2,
          })} USD`);
        }
      })
      .catch(() => {
        if (active) {
          setAssetLabel('-- USD');
          setVolumeLabel('-- USD');
        }
      })
      .finally(() => {
        if (active) {
          setAssetLoading(false);
        }
      });
    return () => {
      active = false;
    };
  }, [open]);

  useEffect(() => {
    if (!open) {
      return undefined;
    }
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setOpen(false);
      }
    };
    document.addEventListener('keydown', handleKeyDown);
    return () => document.removeEventListener('keydown', handleKeyDown);
  }, [open]);

  const copyUid = async () => {
    try {
      await navigator.clipboard.writeText(user.id);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    } catch {
      setCopied(false);
    }
  };

  const handleMenuClick = (id: (typeof menuItems)[number]['id']) => {
    const item = menuItems.find((entry) => entry.id === id);
    if (id === 'overview') {
      setOpen(false);
      return;
    }
    setNotice(`${item?.label ?? '该功能'}暂未开放`);
    window.setTimeout(() => setNotice(''), 1800);
  };

  return (
    <div className="gate-user-bar" ref={rootRef}>
      <Link className="gate-deposit-btn" to="/assets#deposit" onClick={() => setOpen(false)}>
        充值
      </Link>
      <Link className="gate-header-link" to="/assets" onClick={() => setOpen(false)}>
        资产
        <ChevronDown size={14} />
      </Link>
      <Link className="gate-header-link" to="/orders" onClick={() => setOpen(false)}>
        订单
        <ChevronDown size={14} />
      </Link>
      <button
        className={`gate-avatar-btn${open ? ' open' : ''}`}
        onClick={() => setOpen((value) => !value)}
        aria-label={`用户菜单 ${user.name}`}
        aria-expanded={open}
      >
        {user.avatarUrl ? (
          <img className="gate-avatar-img" src={user.avatarUrl} alt={user.name} referrerPolicy="no-referrer" />
        ) : (
          <span className="gate-avatar-img fallback">{userInitial(user.name)}</span>
        )}
      </button>

      {open && (
        <div className="gate-user-dropdown" role="menu" aria-label="账户菜单">
          <div className="gate-user-card">
            {user.avatarUrl ? (
              <img className="gate-user-card-avatar" src={user.avatarUrl} alt={user.name} referrerPolicy="no-referrer" />
            ) : (
              <span className="gate-user-card-avatar fallback">{userInitial(user.name)}</span>
            )}
            <div>
              <strong>{user.name}</strong>
              <button className="gate-uid-line" onClick={copyUid} type="button">
                UID: {uid}
                <Copy size={12} />
                {copied && <em>已复制</em>}
              </button>
            </div>
          </div>

          <div className="gate-user-stats">
            <div>
              <span>最近 30 天交易量</span>
              <strong className={assetLoading ? 'loading' : ''}>{assetLoading ? '计算中…' : volumeLabel}</strong>
            </div>
            <div>
              <span>总资产</span>
              <strong className={assetLoading ? 'loading' : ''}>{assetLoading ? '计算中…' : assetLabel}</strong>
            </div>
          </div>

          <button
            className="gate-switch-account"
            onClick={() => {
              setOpen(false);
              signInWithSupabase();
            }}
          >
            切换账号
          </button>

          <div className="gate-user-menu-list">
            {menuItems.map((item) => {
              const Icon = item.icon;
              const content = (
                <>
                  <Icon size={18} />
                  <span>
                    {item.label}
                    {'emoji' in item && item.emoji ? ` ${item.emoji}` : ''}
                  </span>
                  {'badge' in item && item.badge && <i className="gate-menu-badge warn">{item.badge}</i>}
                  {'tag' in item && item.tag && <i className="gate-menu-badge">{item.tag}</i>}
                </>
              );
              if (item.id === 'overview') {
                return (
                  <Link key={item.id} className="gate-user-menu-item" to="/assets" onClick={() => handleMenuClick(item.id)}>
                    {content}
                  </Link>
                );
              }
              return (
                <button key={item.id} className="gate-user-menu-item" onClick={() => handleMenuClick(item.id)}>
                  {content}
                </button>
              );
            })}
          </div>

          {notice && <div className="gate-user-menu-notice" role="status">{notice}</div>}

          <button
            className="gate-logout-btn"
            onClick={() => {
              setOpen(false);
              onSignOut();
            }}
          >
            <LogOut size={16} />
            退出
          </button>
        </div>
      )}
    </div>
  );
}
