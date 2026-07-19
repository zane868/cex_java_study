import { Bot, ChevronDown, CircleHelp } from 'lucide-react';
import { useState } from 'react';
import { signInWithSupabase } from '@/services/auth';
import { formatPrice, type DemoMarketMakerStatus } from '@/services/market';

export type OrderSide = 'buy' | 'sell';
export type OrderType = 'LIMIT' | 'MARKET';

type TradeTicketProps = {
  apiState: string;
  baseAsset: string;
  baseBalance: number;
  canTrade: boolean;
  defaultOrderPrice: number | null | undefined;
  estimatedAmount: number | null;
  marketMakerStatus: DemoMarketMakerStatus | null;
  orderType: OrderType;
  price: string;
  priceDigits: number;
  priceError: string | null;
  pushState: string;
  quoteAsset: string;
  quoteBalance: number;
  quantity: string;
  quantityDigits: number;
  quantityError: string | null;
  side: OrderSide;
  submitting: boolean;
  validationError: string | null;
  validOrder: boolean;
  onOrderTypeChange: (type: OrderType) => void;
  onPercentChange: (percent: number) => void;
  onPriceChange: (value: string) => void;
  onQuantityChange: (value: string) => void;
  onSideChange: (side: OrderSide) => void;
  onSubmit: () => void;
};

export function TradeTicket({
  apiState,
  baseAsset,
  baseBalance,
  canTrade,
  defaultOrderPrice,
  estimatedAmount,
  marketMakerStatus,
  orderType,
  price,
  priceDigits,
  priceError,
  pushState,
  quoteAsset,
  quoteBalance,
  quantity,
  quantityDigits,
  quantityError,
  side,
  submitting,
  validationError,
  validOrder,
  onOrderTypeChange,
  onPercentChange,
  onPriceChange,
  onQuantityChange,
  onSideChange,
  onSubmit,
}: TradeTicketProps) {
  const [mode, setMode] = useState<'trade' | 'bot'>('trade');
  const [percent, setPercent] = useState(0);

  const choosePercent = (nextPercent: number) => {
    setPercent(nextPercent);
    onPercentChange(nextPercent);
  };
  const referencePrice = marketMakerStatus?.referencePrice ? Number(marketMakerStatus.referencePrice) : null;

  return (
    <aside className="bmtrade-panel bmtrade-ticket">
      <div className="bmtrade-ticket-mode" role="tablist" aria-label="交易模式">
        <button role="tab" aria-selected={mode === 'trade'} className={mode === 'trade' ? 'active' : undefined} onClick={() => setMode('trade')}>交易</button>
        <button role="tab" aria-selected={mode === 'bot'} className={mode === 'bot' ? 'active' : undefined} onClick={() => setMode('bot')}>机器人</button>
      </div>

      {mode === 'bot' ? (
        <div className="bmtrade-bot-panel">
          <Bot size={28} />
          <strong>自动做市机器人</strong>
          <span className={marketMakerStatus?.running ? 'online' : undefined}>{marketMakerStatus?.running ? '运行中' : '等待行情'}</span>
          <dl>
            <div><dt>行情源</dt><dd>{marketMakerStatus?.source === 'OKX_PUBLIC_TICKER' ? 'OKX 公共行情' : '最近基准价'}</dd></div>
            <div><dt>参考价格</dt><dd>{formatPrice(referencePrice, priceDigits)}</dd></div>
            <div><dt>盘口深度</dt><dd>{marketMakerStatus?.depthLevels ?? 0} 档 / 双边</dd></div>
            <div><dt>挂单数量</dt><dd>{marketMakerStatus?.restingOrders ?? 0}</dd></div>
          </dl>
          <p>机器人只维护教学用模拟订单簿，不连接真实账户，也不会产生真实资金损益。</p>
        </div>
      ) : (
        <>
          <div className="bmtrade-ticket-selectors">
            <button>模拟现货 <ChevronDown size={13} /></button>
            <button>1x <ChevronDown size={13} /></button>
          </div>
          <div className="bmtrade-position-tabs">
            <button className={side === 'buy' ? 'active buy' : undefined} onClick={() => onSideChange('buy')}>买入</button>
            <button className={side === 'sell' ? 'active sell' : undefined} onClick={() => onSideChange('sell')}>卖出</button>
          </div>
          <div className="bmtrade-order-types">
            <button className={orderType === 'LIMIT' ? 'active' : undefined} onClick={() => onOrderTypeChange('LIMIT')}>限价</button>
            <button className={orderType === 'MARKET' ? 'active' : undefined} onClick={() => onOrderTypeChange('MARKET')}>市价</button>
            <button disabled>计划 <ChevronDown size={11} /></button>
            <CircleHelp size={13} />
          </div>
          <div className="bmtrade-balance">可用余额: {canTrade ? (side === 'buy' ? `${quoteBalance.toLocaleString(undefined, { minimumFractionDigits: 2 })} ${quoteAsset}` : `${baseBalance.toLocaleString()} ${baseAsset}`) : '0.00000000'} <CircleHelp size={12} /></div>

          <div className="bmtrade-order-form">
            <div className="bmtrade-order-field">
              <label className={priceError ? 'invalid' : undefined}>
                <span>单价</span>
                <input
                  aria-describedby={priceError ? 'trade-price-error' : undefined}
                  aria-invalid={Boolean(priceError)}
                  autoComplete="off"
                  inputMode="decimal"
                  maxLength={28}
                  value={orderType === 'MARKET' ? '' : price}
                  placeholder={orderType === 'MARKET' ? '按当前对手价成交' : undefined}
                  disabled={!canTrade || orderType === 'MARKET'}
                  onChange={(event) => onPriceChange(event.target.value)}
                />
                <b>{quoteAsset}</b>
              </label>
              {priceError && <p id="trade-price-error" role="alert">{priceError}</p>}
            </div>
            <div className="bmtrade-order-field">
              <label className={quantityError ? 'invalid' : undefined}>
                <span>数量</span>
                <input
                  aria-describedby={quantityError ? 'trade-quantity-error' : undefined}
                  aria-invalid={Boolean(quantityError)}
                  autoComplete="off"
                  inputMode="decimal"
                  maxLength={28}
                  placeholder={`最多 ${quantityDigits} 位小数`}
                  value={quantity}
                  disabled={!canTrade}
                  onChange={(event) => onQuantityChange(event.target.value)}
                />
                <b>{baseAsset}</b>
              </label>
              {quantityError && <p id="trade-quantity-error" role="alert">{quantityError}</p>}
            </div>
            <div className="bmtrade-percent-slider">
              <div className="bmtrade-slider-track"><i style={{ width: `${percent}%` }} /></div>
              {[0, 25, 50, 75, 100].map((item) => (
                <button key={item} aria-label={`使用 ${item}% 余额`} aria-pressed={percent === item} className={percent >= item ? 'active' : undefined} onClick={() => choosePercent(item)} />
              ))}
              <span>{percent}%</span>
            </div>
            <label>
              <span>交易额</span>
              <input readOnly value={estimatedAmount == null ? '--' : estimatedAmount.toLocaleString(undefined, { maximumFractionDigits: 2 })} />
              <b>{quoteAsset}</b>
            </label>
            {canTrade && validationError && <p className="bmtrade-order-error" role="alert">{validationError}</p>}
          </div>

          <div className="bmtrade-ticket-actions">
            <button className={canTrade ? side : 'register'} disabled={submitting || (canTrade && !validOrder)} onClick={onSubmit}>
              {submitting ? '提交中...' : canTrade ? `${side === 'buy' ? '买入' : '卖出'} ${baseAsset}` : 'GitHub 登录'}
            </button>
            {!canTrade && <button className="login" onClick={signInWithSupabase}>登录</button>}
          </div>
          <div className="bmtrade-ticket-meta">
            <span>{orderType === 'MARKET' ? '参考对手价' : '委托价格'} {formatPrice(orderType === 'MARKET' ? defaultOrderPrice : Number(price), priceDigits)}</span>
            <span>{apiState}</span>
            <span>{pushState}</span>
          </div>
        </>
      )}
    </aside>
  );
}
