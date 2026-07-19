import { CircleHelp } from 'lucide-react';
import { useState } from 'react';
import { signInWithSupabase } from '@/services/auth';
import { formatPrice } from '@/services/market';
import type { PerpetualAccount, PerpetualContract } from '@/services/perpetual';

const LEVERAGE_OPTIONS = [1, 2, 3, 5, 10, 20, 25, 50, 75, 100] as const;

type PerpetualTicketProps = {
  account: PerpetualAccount | null;
  action: 'OPEN' | 'CLOSE';
  apiState: string;
  canTrade: boolean;
  contract: PerpetualContract | null;
  direction: 'LONG' | 'SHORT';
  estimatedFee: number | null;
  estimatedMargin: number | null;
  leverage: number;
  orderType: 'LIMIT' | 'MARKET';
  price: string;
  quantity: string;
  submitting: boolean;
  validationError: string | null;
  validOrder: boolean;
  onActionChange: (action: 'OPEN' | 'CLOSE') => void;
  onDirectionChange: (direction: 'LONG' | 'SHORT') => void;
  onLeverageChange: (leverage: number) => void;
  onOrderTypeChange: (type: 'LIMIT' | 'MARKET') => void;
  onPercentChange: (percent: number) => void;
  onPriceChange: (price: string) => void;
  onQuantityChange: (quantity: string) => void;
  onSubmit: () => void;
};

export function PerpetualTicket({
  account,
  action,
  apiState,
  canTrade,
  contract,
  direction,
  estimatedFee,
  estimatedMargin,
  leverage,
  orderType,
  price,
  quantity,
  submitting,
  validationError,
  validOrder,
  onActionChange,
  onDirectionChange,
  onLeverageChange,
  onOrderTypeChange,
  onPercentChange,
  onPriceChange,
  onQuantityChange,
  onSubmit,
}: PerpetualTicketProps) {
  const [percent, setPercent] = useState(0);
  const priceDigits = contract?.priceScale ?? 2;
  const quantityDigits = contract?.quantityScale ?? 4;
  const choosePercent = (nextPercent: number) => {
    setPercent(nextPercent);
    onPercentChange(nextPercent);
  };
  const actionLabel = action === 'OPEN' ? '开仓' : '平仓';
  const directionLabel = direction === 'LONG' ? '多' : '空';

  return (
    <aside className="bmtrade-panel bmtrade-ticket bmtrade-perpetual-ticket">
      <div className="bmtrade-ticket-mode" role="tablist" aria-label="合约操作">
        <button role="tab" aria-selected={action === 'OPEN'} className={action === 'OPEN' ? 'active' : undefined} onClick={() => onActionChange('OPEN')}>开仓</button>
        <button role="tab" aria-selected={action === 'CLOSE'} className={action === 'CLOSE' ? 'active' : undefined} onClick={() => onActionChange('CLOSE')}>平仓</button>
      </div>

      <div className="bmtrade-ticket-selectors">
        <button type="button">USDT 逐仓</button>
        <label className="bmtrade-leverage-select">
          <span className="sr-only">杠杆倍数</span>
          <select value={leverage} disabled={!canTrade} onChange={(event) => onLeverageChange(Number(event.target.value))}>
            {LEVERAGE_OPTIONS.filter((item) => item <= (contract?.maxLeverage ?? 100)).map((item) => (
              <option key={item} value={item}>{item}x</option>
            ))}
          </select>
        </label>
      </div>

      <div className="bmtrade-position-tabs">
        <button className={direction === 'LONG' ? 'active buy' : undefined} onClick={() => onDirectionChange('LONG')}>{action === 'OPEN' ? '开多' : '平多'}</button>
        <button className={direction === 'SHORT' ? 'active sell' : undefined} onClick={() => onDirectionChange('SHORT')}>{action === 'OPEN' ? '开空' : '平空'}</button>
      </div>

      <div className="bmtrade-order-types">
        <button className={orderType === 'LIMIT' ? 'active' : undefined} onClick={() => onOrderTypeChange('LIMIT')}>限价</button>
        <button className={orderType === 'MARKET' ? 'active' : undefined} onClick={() => onOrderTypeChange('MARKET')}>市价</button>
        <button disabled>计划</button>
        <CircleHelp size={13} />
      </div>

      <div className="bmtrade-balance">
        可用保证金: {canTrade && account ? `${account.availableBalance.toLocaleString(undefined, { maximumFractionDigits: 2 })} USDT` : '--'} <CircleHelp size={12} />
      </div>

      <div className="bmtrade-order-form">
        <div className="bmtrade-order-field">
          <label>
            <span>委托价</span>
            <input
              aria-label="合约委托价"
              autoComplete="off"
              inputMode="decimal"
              maxLength={28}
              value={orderType === 'MARKET' ? '' : price}
              placeholder={orderType === 'MARKET' ? '按对手价成交' : undefined}
              disabled={!canTrade || orderType === 'MARKET'}
              onChange={(event) => onPriceChange(event.target.value)}
            />
            <b>USDT</b>
          </label>
        </div>
        <div className="bmtrade-order-field">
          <label>
            <span>数量</span>
            <input
              aria-label="合约数量"
              autoComplete="off"
              inputMode="decimal"
              maxLength={28}
              placeholder={`最多 ${quantityDigits} 位小数`}
              value={quantity}
              disabled={!canTrade}
              onChange={(event) => onQuantityChange(event.target.value)}
            />
            <b>{contract?.underlyingAsset ?? '--'}</b>
          </label>
        </div>
        <div className="bmtrade-percent-slider">
          <div className="bmtrade-slider-track"><i style={{ width: `${percent}%` }} /></div>
          {[0, 25, 50, 75, 100].map((item) => (
            <button key={item} aria-label={`使用 ${item}% 可用额度`} aria-pressed={percent === item} className={percent >= item ? 'active' : undefined} onClick={() => choosePercent(item)} />
          ))}
          <span>{percent}%</span>
        </div>
        <div className="bmtrade-perpetual-estimate">
          <span>预计保证金 <b>{estimatedMargin == null ? '--' : estimatedMargin.toLocaleString(undefined, { maximumFractionDigits: 4 })} USDT</b></span>
          <span>预计手续费 <b>{estimatedFee == null ? '--' : estimatedFee.toLocaleString(undefined, { maximumFractionDigits: 4 })} USDT</b></span>
          <span>参考成交价 <b>{formatPrice(contract?.markPrice, priceDigits)}</b></span>
        </div>
        {canTrade && validationError && <p className="bmtrade-order-error" role="alert">{validationError}</p>}
      </div>

      <div className="bmtrade-ticket-actions">
        <button className={canTrade ? (direction === 'LONG' ? 'buy' : 'sell') : 'register'} disabled={submitting || (canTrade && !validOrder)} onClick={onSubmit}>
          {submitting ? '提交中...' : canTrade ? `${actionLabel}${directionLabel} ${contract?.underlyingAsset ?? ''}` : 'GitHub 登录'}
        </button>
        {!canTrade && <button className="login" onClick={signInWithSupabase}>登录</button>}
      </div>
      <div className="bmtrade-ticket-meta">
        <span>最高杠杆 {contract?.maxLeverage ?? '--'}x · 维持保证金率 {contract ? `${(contract.maintenanceMarginRate * 100).toFixed(2)}%` : '--'}</span>
        <span>{apiState}</span>
        <span>逐仓风险由后端标记价任务持续检查</span>
      </div>
    </aside>
  );
}
