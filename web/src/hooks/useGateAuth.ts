import { useEffect, useState } from 'react';
import {
  currentUser,
  initializeSupabaseAuth,
  isLoggedIn,
  signOut,
  subscribeAuthState,
  type SessionUser,
} from '@/services/auth';
import { bootstrapWallets } from '@/services/assets';

export function useGateAuth() {
  const [loggedIn, setLoggedIn] = useState(isLoggedIn());
  const [user, setUser] = useState<SessionUser | null>(currentUser());

  const syncAuthState = () => {
    setLoggedIn(isLoggedIn());
    setUser(currentUser());
  };

  const handleSignOut = async () => {
    await signOut();
    syncAuthState();
  };

  useEffect(() => {
    let active = true;
    const unsubscribe = subscribeAuthState(syncAuthState);
    initializeSupabaseAuth()
      .then((session) => {
        if (active) {
          syncAuthState();
        }
        if (session) {
          return bootstrapWallets();
        }
        return undefined;
      })
      .catch(() => {
        // 登录或钱包初始化失败不阻断公开行情；回调页和资产页会展示具体错误。
      });
    return () => {
      active = false;
      unsubscribe();
    };
  }, []);

  return { loggedIn, user, handleSignOut, syncAuthState };
}
