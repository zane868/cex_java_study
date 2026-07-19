import { useEffect, useState } from 'react';
import { history } from 'umi';
import { bootstrapWallets } from '@/services/assets';
import { consumeAuthNext, initializeSupabaseAuth } from '@/services/auth';
import '@/pages/trade-gate.css';

export default function AuthCallbackPage() {
  const [message, setMessage] = useState('正在完成 GitHub 登录…');

  useEffect(() => {
    let active = true;
    initializeSupabaseAuth()
      .then(async (session) => {
        if (!session) {
          throw new Error('没有获取到 Supabase 登录会话');
        }
        if (active) {
          setMessage('正在创建 EVM、Solana、Tron 托管钱包…');
        }
        await bootstrapWallets();
        history.replace(consumeAuthNext());
      })
      .catch((error) => {
        if (active) {
          setMessage(`登录失败：${error instanceof Error ? error.message : 'unknown error'}`);
        }
      });
    return () => {
      active = false;
    };
  }, []);

  return (
    <main className="gate-shell">
      <section className="gate-chain-login-panel" style={{ minHeight: '100vh' }}>
        <strong>{message}</strong>
        <span>钱包私钥仅在后端生成并加密保存，不会发送到浏览器。</span>
      </section>
    </main>
  );
}
