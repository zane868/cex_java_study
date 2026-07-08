import { useEffect, useState } from 'react';
import { currentUser, handleSupabaseCallback, isLoggedIn, signOut, type SessionUser } from '@/services/auth';
import { fetchWalletOverview } from '@/services/assets';

export function useGateAuth() {
  const [loggedIn, setLoggedIn] = useState(isLoggedIn());
  const [user, setUser] = useState<SessionUser | null>(currentUser());

  const syncAuthState = () => {
    setLoggedIn(isLoggedIn());
    setUser(currentUser());
  };

  const handleSignOut = () => {
    signOut();
    syncAuthState();
  };

  useEffect(() => {
    handleSupabaseCallback();
    syncAuthState();
    if (isLoggedIn()) {
      fetchWalletOverview().catch(() => {
        // 登录后的钱包托管地址由后端兜底生成；这里失败不打断页面渲染，资产页会展示具体错误。
      });
    }
  }, []);

  return { loggedIn, user, handleSignOut, syncAuthState };
}
