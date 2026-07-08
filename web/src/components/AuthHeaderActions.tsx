import { Github } from 'lucide-react';
import { GateUserMenu } from '@/components/GateUserMenu';
import { signInWithSupabase, type SessionUser, userInitial } from '@/services/auth';

type AuthHeaderActionsProps = {
  loggedIn: boolean;
  user: SessionUser | null;
  onSignOut: () => void;
  compact?: boolean;
  gateStyle?: boolean;
  totalAssets?: string;
};

export function AuthHeaderActions({
  loggedIn,
  user,
  onSignOut,
  compact = false,
  gateStyle = false,
  totalAssets,
}: AuthHeaderActionsProps) {
  if (loggedIn && user) {
    if (gateStyle) {
      return (
        <GateUserMenu
          user={user}
          onSignOut={onSignOut}
          totalAssets={totalAssets}
        />
      );
    }

    return (
      <div className="header-auth logged-in">
        <div className="user-chip" aria-label={`已登录用户 ${user.name}`}>
          {user.avatarUrl ? (
            <img
              className="user-avatar"
              src={user.avatarUrl}
              alt={user.name}
              referrerPolicy="no-referrer"
              loading="lazy"
            />
          ) : (
            <span className="user-avatar fallback">{userInitial(user.name)}</span>
          )}
          <span className="user-meta">
            <strong>{user.name}</strong>
            {!compact && user.email && <em>{user.email}</em>}
          </span>
        </div>
        <button className="icon-btn sign-out-btn" onClick={onSignOut} aria-label="退出登录">
          退出
        </button>
      </div>
    );
  }

  return (
    <div className="header-auth">
      {gateStyle ? (
        <button className="primary-auth gate-register-btn" onClick={() => signInWithSupabase()} aria-label="GitHub 授权登录">
          GitHub 登录
        </button>
      ) : (
        <button className="oauth-btn" onClick={() => signInWithSupabase()} aria-label="GitHub 授权登录">
          <Github size={16} />
          GitHub
        </button>
      )}
    </div>
  );
}
