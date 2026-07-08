import { useEffect, useState } from 'react';
import { Link } from 'umi';
import { GateShell } from '@/components/GateShell';
import { useGateAuth } from '@/hooks/useGateAuth';
import {
  ACTIVE_SYMBOL,
  fetchRecentTrades,
  openOrders,
  tradesToRows,
  type RecentTrade,
} from '@/services/market';
import { signInWithSupabase } from '@/services/auth';

type OrderTab = 'open' | 'trades';

export default function OrdersPage() {
  const { loggedIn } = useGateAuth();
  const [tab, setTab] = useState<OrderTab>('open');
  const [recentTrades, setRecentTrades] = useState<RecentTrade[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    fetchRecentTrades(ACTIVE_SYMBOL, 50)
      .then((trades) => setRecentTrades(tradesToRows(trades)))
      .catch(() => setRecentTrades([]))
      .finally(() => setLoading(false));
  }, []);

  return (
    <GateShell activeNav="orders">
      <div className="gate-page">
        <div className="gate-page-head">
          <div>
            <h1 className="gate-page-title">订单中心</h1>
            <p className="gate-page-desc">当前委托与成交记录 · 撮合引擎</p>
          </div>
          <Link className="gate-page-link" to="/trade">
            去交易
          </Link>
        </div>

        <section className="gate-section">
          <div className="gate-bottom-tabs gate-section-tabs">
            <button className={tab === 'open' ? 'active' : undefined} onClick={() => setTab('open')}>
              当前委托
            </button>
            <button className={tab === 'trades' ? 'active' : undefined} onClick={() => setTab('trades')}>
              成交记录
            </button>
          </div>

          <div className="gate-section-body">
            {tab === 'open' && (
              loggedIn ? (
                <>
                  <div className="gate-table-head">
                    <span>交易对</span>
                    <span>方向</span>
                    <span>价格</span>
                    <span>数量</span>
                    <span>已成交</span>
                    <span>状态</span>
                  </div>
                  {openOrders.map((order) => (
                    <div className="gate-table-row" key={`${order.symbol}-${order.price}-${order.side}`}>
                      <span>{order.symbol}</span>
                      <span style={{ color: order.side === '买入' ? 'var(--gate-up)' : 'var(--gate-down)' }}>
                        {order.side}
                      </span>
                      <span>{order.price}</span>
                      <span>{order.amount}</span>
                      <span>{order.filled}</span>
                      <span>{order.status}</span>
                    </div>
                  ))}
                </>
              ) : (
                <div className="gate-empty-block">
                  <p>登录后查看当前委托</p>
                  <button className="gate-submit login" onClick={() => signInWithSupabase()}>
                    GitHub 授权登录
                  </button>
                </div>
              )
            )}

            {tab === 'trades' && (
              loading ? (
                <div className="gate-empty">加载中...</div>
              ) : recentTrades.length === 0 ? (
                <div className="gate-empty">暂无成交记录</div>
              ) : (
                <>
                  <div className="gate-table-head gate-table-head-4">
                    <span>价格</span>
                    <span>数量</span>
                    <span>方向</span>
                    <span>时间</span>
                  </div>
                  {recentTrades.map((trade) => (
                    <div className="gate-table-row gate-table-row-4" key={`${trade.time}-${trade.amount}-${trade.price}`}>
                      <span>{trade.price}</span>
                      <span>{trade.amount}</span>
                      <span style={{ color: trade.side === 'buy' ? 'var(--gate-up)' : 'var(--gate-down)' }}>
                        {trade.side === 'buy' ? '买入' : '卖出'}
                      </span>
                      <span>{trade.time}</span>
                    </div>
                  ))}
                </>
              )
            )}
          </div>
        </section>
      </div>
    </GateShell>
  );
}
