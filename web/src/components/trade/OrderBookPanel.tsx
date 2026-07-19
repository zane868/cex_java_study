import { ChevronDown, MoreHorizontal } from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import type { CSSProperties } from 'react';
import { LoadingSkeleton } from '@/components/LoadingSkeleton';
import { formatPrice, type BookRow, type DemoMarketMakerStatus, type RecentTrade } from '@/services/market';

type BookDisplay = 'both' | 'asks' | 'bids';
type MarketPanelTab = 'book' | 'trades';

type OrderBookPanelProps = {
  asks: BookRow[];
  baseAsset: string;
  bids: BookRow[];
  midPrice: string;
  marketMakerStatus: DemoMarketMakerStatus | null;
  priceTick: string;
  quoteAsset: string;
  recentTrades: RecentTrade[];
  loading?: boolean;
};

function AnimatedBookRow({ row, side, index }: { row: BookRow; side: 'ask' | 'bid'; index: number }) {
  const previous = useRef({ amount: row.rawAmount, total: row.total });
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    if (previous.current.amount !== row.rawAmount || previous.current.total !== row.total) {
      previous.current = { amount: row.rawAmount, total: row.total };
      setRevision((value) => value + 1);
    }
  }, [row.rawAmount, row.total]);

  return (
    <div
      className={`bmtrade-book-row ${side}`}
      style={{ '--row-delay': `${Math.min(index, 10) * 14}ms` } as CSSProperties}
    >
      <i className="bmtrade-depth-bar" style={{ width: `${row.depth}%` }} />
      {revision > 0 && <em className="bmtrade-row-flash" key={revision} />}
      <span>{row.price}</span>
      <span>{row.amount}</span>
      <span>{row.total}</span>
    </div>
  );
}

function BookRows({ rows, side }: { rows: BookRow[]; side: 'ask' | 'bid' }) {
  return (
    <>
      {rows.map((row, index) => (
        <AnimatedBookRow row={row} side={side} index={index} key={`${side}-${row.rawPrice}`} />
      ))}
    </>
  );
}

function BookViewIcon({ mode }: { mode: BookDisplay }) {
  return (
    <span className={`bmtrade-book-view-icon ${mode}`} aria-hidden="true">
      <i /><i /><i />
    </span>
  );
}

function formatBookQuantity(value: number) {
  if (value >= 1000) {
    return `${(value / 1000).toLocaleString(undefined, { maximumFractionDigits: 2 })}K`;
  }
  return value.toLocaleString(undefined, { maximumFractionDigits: 4 });
}

function cumulativeRows(rows: BookRow[], side: 'ask' | 'bid') {
  const cumulative = new Array<number>(rows.length).fill(0);
  let running = 0;
  if (side === 'ask') {
    for (let index = rows.length - 1; index >= 0; index -= 1) {
      running += rows[index].rawAmount;
      cumulative[index] = running;
    }
  } else {
    rows.forEach((row, index) => {
      running += row.rawAmount;
      cumulative[index] = running;
    });
  }
  const maxCumulative = Math.max(...cumulative, 1);
  return rows.map((row, index) => ({
    ...row,
    total: formatBookQuantity(cumulative[index]),
    depth: Math.max(6, Math.round((cumulative[index] / maxCumulative) * 100)),
  }));
}

export function OrderBookPanel({
  asks,
  baseAsset,
  bids,
  midPrice,
  marketMakerStatus,
  priceTick,
  quoteAsset,
  recentTrades,
  loading = false,
}: OrderBookPanelProps) {
  const [tab, setTab] = useState<MarketPanelTab>('book');
  const [display, setDisplay] = useState<BookDisplay>('both');
  const rowLimit = display === 'both' ? 10 : 20;
  const visibleAsks = cumulativeRows(display === 'bids' ? [] : asks.slice(-rowLimit), 'ask');
  const visibleBids = cumulativeRows(display === 'asks' ? [] : bids.slice(0, rowLimit), 'bid');
  const askLiquidity = asks.reduce((total, row) => total + row.rawAmount, 0);
  const bidLiquidity = bids.reduce((total, row) => total + row.rawAmount, 0);
  const totalLiquidity = askLiquidity + bidLiquidity;
  const bidRatio = totalLiquidity > 0 ? bidLiquidity / totalLiquidity * 100 : 50;
  const askRatio = 100 - bidRatio;
  const priceDirection = recentTrades[0]?.side === 'sell' ? 'down' : 'up';

  return (
    <aside className="bmtrade-panel bmtrade-orderbook" id="matching">
      <div className="bmtrade-panel-tabs" role="tablist" aria-label="市场数据">
        <button role="tab" aria-selected={tab === 'book'} className={tab === 'book' ? 'active' : undefined} onClick={() => setTab('book')}>订单簿</button>
        <button role="tab" aria-selected={tab === 'trades'} className={tab === 'trades' ? 'active' : undefined} onClick={() => setTab('trades')}>最新成交</button>
        <button className="bmtrade-book-more" aria-label="订单簿设置" title={marketMakerStatus?.running ? '后端做市运行中' : '等待行情'}><MoreHorizontal size={18} /></button>
      </div>

      {tab === 'book' ? (
        <>
          <div className="bmtrade-book-tools">
            <div>
              <button aria-label="显示买卖盘" aria-pressed={display === 'both'} className={display === 'both' ? 'active' : undefined} onClick={() => setDisplay('both')}><BookViewIcon mode="both" /></button>
              <button aria-label="仅显示买盘" aria-pressed={display === 'bids'} className={display === 'bids' ? 'active' : undefined} onClick={() => setDisplay('bids')}><BookViewIcon mode="bids" /></button>
              <button aria-label="仅显示卖盘" aria-pressed={display === 'asks'} className={display === 'asks' ? 'active' : undefined} onClick={() => setDisplay('asks')}><BookViewIcon mode="asks" /></button>
            </div>
            <button className="bmtrade-tick-size">{priceTick} <ChevronDown size={12} /></button>
          </div>
          <div className="bmtrade-book-head">
            <span>单价({quoteAsset})</span><span>数量({baseAsset})</span><span>累计({baseAsset})</span>
          </div>
          <div className="bmtrade-book-body">
            {loading ? (
              <div className="bmtrade-book-skeleton" role="status" aria-label="正在加载订单簿">
                {[1, 2, 3, 4, 5].map((row) => <LoadingSkeleton className="book-row" key={`ask-${row}`} />)}
                <LoadingSkeleton className="book-price" />
                {[1, 2, 3, 4, 5].map((row) => <LoadingSkeleton className="book-row" key={`bid-${row}`} />)}
              </div>
            ) : (
              <>
                <BookRows rows={visibleAsks} side="ask" />
                <div className={`bmtrade-mid-price ${priceDirection}`}>
                  <strong key={`${midPrice}-${priceDirection}`}>{midPrice} <b>{priceDirection === 'up' ? '↑' : '↓'}</b></strong>
                  <span>{midPrice}</span>
                </div>
                <BookRows rows={visibleBids} side="bid" />
              </>
            )}
          </div>
          <div className="bmtrade-book-ratio" aria-label="买卖盘比例">
            <span>买 {bidRatio.toFixed(2)}%</span><i style={{ '--bid-ratio': `${bidRatio}%` } as CSSProperties} /><span>{askRatio.toFixed(2)}% 卖</span>
          </div>
        </>
      ) : (
        <div className="bmtrade-recent-list">
          <div className="bmtrade-book-head"><span>价格({quoteAsset})</span><span>数量({baseAsset})</span><span>时间</span></div>
          {recentTrades.map((trade) => (
            <div className="bmtrade-book-row" key={trade.tradeId}>
              <span className={trade.side === 'buy' ? 'up' : 'down'}>{trade.price}</span>
              <span>{trade.amount}</span>
              <span>{trade.time}</span>
            </div>
          ))}
          {recentTrades.length === 0 && <div className="gate-empty">暂无成交</div>}
        </div>
      )}
    </aside>
  );
}
