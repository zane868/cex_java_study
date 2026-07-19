import { useCallback, useEffect, useState } from 'react';
import {
  fetchPerpetualAccount,
  fetchPerpetualFills,
  fetchPerpetualLedger,
  fetchPerpetualOrders,
  fetchPerpetualPositionHistory,
  type PerpetualAccount,
  type PerpetualFill,
  type PerpetualLedgerEntry,
  type PerpetualOrder,
  type PerpetualPositionHistory,
} from '@/services/perpetual';

const POLL_INTERVAL_MS = 5000;

export function usePerpetualAccount(loggedIn: boolean) {
  const [account, setAccount] = useState<PerpetualAccount | null>(null);
  const [orders, setOrders] = useState<PerpetualOrder[]>([]);
  const [fills, setFills] = useState<PerpetualFill[]>([]);
  const [ledger, setLedger] = useState<PerpetualLedgerEntry[]>([]);
  const [positionHistory, setPositionHistory] = useState<PerpetualPositionHistory[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const refresh = useCallback(async (silent = false) => {
    if (!loggedIn) {
      setAccount(null);
      setOrders([]);
      setFills([]);
      setLedger([]);
      setPositionHistory([]);
      setError('');
      return;
    }
    if (!silent) setLoading(true);
    try {
      const [nextAccount, nextOrders, nextFills, nextLedger, nextPositionHistory] = await Promise.all([
        fetchPerpetualAccount(),
        fetchPerpetualOrders('ALL'),
        fetchPerpetualFills(),
        fetchPerpetualLedger(),
        fetchPerpetualPositionHistory(),
      ]);
      setAccount(nextAccount);
      setOrders(nextOrders);
      setFills(nextFills);
      setLedger(nextLedger);
      setPositionHistory(nextPositionHistory);
      setError('');
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : '合约账户同步失败');
    } finally {
      if (!silent) setLoading(false);
    }
  }, [loggedIn]);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  useEffect(() => {
    if (!loggedIn) return undefined;
    const timer = window.setInterval(() => {
      if (document.visibilityState === 'visible') void refresh(true);
    }, POLL_INTERVAL_MS);
    return () => window.clearInterval(timer);
  }, [loggedIn, refresh]);

  return { account, error, fills, ledger, loading, orders, positionHistory, refresh };
}
