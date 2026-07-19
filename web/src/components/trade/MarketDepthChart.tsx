import { ChevronDown, Maximize2, Pencil } from 'lucide-react';
import { useMemo, useState, type PointerEvent } from 'react';
import { formatPrice, type BookRow } from '@/services/market';

type MarketDepthChartProps = {
  asks: BookRow[];
  baseAsset: string;
  bids: BookRow[];
  midPrice: number | null | undefined;
  priceDigits: number;
  quoteAsset: string;
};

type DepthPoint = {
  cumulative: number;
  price: number;
  side: 'bid' | 'ask';
  x: number;
  y: number;
};

const VIEWBOX_WIDTH = 1000;
const VIEWBOX_HEIGHT = 500;
const PLOT_LEFT = 18;
const PLOT_RIGHT = 952;
const PLOT_TOP = 62;
const PLOT_BOTTOM = 454;

function compactQuantity(value: number) {
  if (value >= 1_000_000) return `${(value / 1_000_000).toFixed(value >= 10_000_000 ? 0 : 1)}M`;
  if (value >= 1_000) return `${(value / 1_000).toFixed(value >= 10_000 ? 0 : 1)}K`;
  return value.toLocaleString(undefined, { maximumFractionDigits: 2 });
}

function stepPath(points: DepthPoint[]) {
  if (points.length === 0) return '';
  return points.slice(1).reduce(
    (path, point) => `${path} H ${point.x.toFixed(2)} V ${point.y.toFixed(2)}`,
    `M ${points[0].x.toFixed(2)} ${points[0].y.toFixed(2)}`,
  );
}

function fillPath(points: DepthPoint[]) {
  if (points.length === 0) return '';
  return `${stepPath(points)} L ${points.at(-1)?.x.toFixed(2)} ${PLOT_BOTTOM} L ${points[0].x.toFixed(2)} ${PLOT_BOTTOM} Z`;
}

export function MarketDepthChart({
  asks,
  baseAsset,
  bids,
  midPrice,
  priceDigits,
  quoteAsset,
}: MarketDepthChartProps) {
  const [hovered, setHovered] = useState<DepthPoint | null>(null);
  const chart = useMemo(() => {
    const normalizedMid = midPrice && midPrice > 0
      ? midPrice
      : bids[0]?.rawPrice ?? asks.at(-1)?.rawPrice ?? 1;
    const bidLevels = [...bids].sort((left, right) => right.rawPrice - left.rawPrice);
    const askLevels = [...asks].sort((left, right) => left.rawPrice - right.rawPrice);

    let bidRunning = 0;
    const bidCumulative = bidLevels.map((level) => {
      bidRunning += level.rawAmount;
      return { cumulative: bidRunning, price: level.rawPrice, side: 'bid' as const };
    }).reverse();
    let askRunning = 0;
    const askCumulative = askLevels.map((level) => {
      askRunning += level.rawAmount;
      return { cumulative: askRunning, price: level.rawPrice, side: 'ask' as const };
    });

    const lowestBid = bidCumulative[0]?.price ?? normalizedMid * 0.995;
    const highestAsk = askCumulative.at(-1)?.price ?? normalizedMid * 1.005;
    const distance = Math.max(normalizedMid - lowestBid, highestAsk - normalizedMid, normalizedMid * 0.0001);
    const domainMin = normalizedMid - distance * 1.16;
    const domainMax = normalizedMid + distance * 1.16;
    const maxCumulative = Math.max(bidRunning, askRunning, 1);
    const yMax = maxCumulative * 1.14;
    const x = (price: number) => PLOT_LEFT + (price - domainMin) / (domainMax - domainMin) * (PLOT_RIGHT - PLOT_LEFT);
    const y = (quantity: number) => PLOT_BOTTOM - quantity / yMax * (PLOT_BOTTOM - PLOT_TOP);
    const point = (item: { cumulative: number; price: number; side: 'bid' | 'ask' }): DepthPoint => ({
      ...item,
      x: x(item.price),
      y: y(item.cumulative),
    });

    const interactiveBids = bidCumulative.map(point);
    const interactiveAsks = askCumulative.map(point);
    const bidSeries = [
      point({ cumulative: bidRunning, price: domainMin, side: 'bid' }),
      ...interactiveBids,
      point({ cumulative: 0, price: normalizedMid, side: 'bid' }),
    ];
    const askSeries = [
      point({ cumulative: 0, price: normalizedMid, side: 'ask' }),
      ...interactiveAsks,
      point({ cumulative: askRunning, price: domainMax, side: 'ask' }),
    ];

    return {
      askFill: fillPath(askSeries),
      askLine: stepPath(askSeries),
      bidFill: fillPath(bidSeries),
      bidLine: stepPath(bidSeries),
      domainMax,
      domainMin,
      interactivePoints: [...interactiveBids, ...interactiveAsks],
      maxCumulative,
      midX: x(normalizedMid),
      normalizedMid,
      y,
    };
  }, [asks, bids, midPrice]);

  const handlePointerMove = (event: PointerEvent<SVGSVGElement>) => {
    if (chart.interactivePoints.length === 0) return;
    const rect = event.currentTarget.getBoundingClientRect();
    const viewX = (event.clientX - rect.left) / rect.width * VIEWBOX_WIDTH;
    const closest = chart.interactivePoints.reduce((current, point) => (
      Math.abs(point.x - viewX) < Math.abs(current.x - viewX) ? point : current
    ));
    setHovered(closest);
  };

  if (asks.length === 0 && bids.length === 0) {
    return <div className="bmtrade-depth-empty">等待盘口深度数据...</div>;
  }

  return (
    <div className="bmtrade-depth-chart">
      <div className="bmtrade-depth-toolbar">
        <button aria-label="深度图绘图工具"><Pencil size={16} /></button>
        <div><button>最新价格 <ChevronDown size={12} /></button><button aria-label="全屏深度图"><Maximize2 size={16} /></button></div>
      </div>
      <svg
        viewBox={`0 0 ${VIEWBOX_WIDTH} ${VIEWBOX_HEIGHT}`}
        preserveAspectRatio="none"
        role="img"
        aria-label={`${baseAsset}/${quoteAsset} 买卖盘累计深度图`}
        onPointerMove={handlePointerMove}
        onPointerLeave={() => setHovered(null)}
      >
        <defs>
          <linearGradient id="bmtrade-depth-bid-gradient" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stopColor="#00d39b" stopOpacity="0.2" />
            <stop offset="1" stopColor="#00d39b" stopOpacity="0.07" />
          </linearGradient>
          <linearGradient id="bmtrade-depth-ask-gradient" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stopColor="#ff375f" stopOpacity="0.21" />
            <stop offset="1" stopColor="#ff375f" stopOpacity="0.08" />
          </linearGradient>
        </defs>

        {[0.25, 0.5, 0.75, 1].map((ratio) => {
          const quantity = chart.maxCumulative * ratio;
          const y = chart.y(quantity);
          return (
            <g key={ratio}>
              <line x1={PLOT_LEFT} y1={y} x2={PLOT_RIGHT} y2={y} className="grid-line" />
              <line x1={PLOT_RIGHT} y1={y} x2={PLOT_RIGHT + 7} y2={y} className="axis-tick" />
              <text x={PLOT_RIGHT - 3} y={y - 7} textAnchor="end" className="axis-label">{compactQuantity(quantity)}</text>
            </g>
          );
        })}

        {[0, 0.25, 0.5, 0.75, 1].map((ratio) => {
          const price = chart.domainMin + (chart.domainMax - chart.domainMin) * ratio;
          const x = PLOT_LEFT + (PLOT_RIGHT - PLOT_LEFT) * ratio;
          return <text key={ratio} x={x} y="482" textAnchor={ratio === 0 ? 'start' : ratio === 1 ? 'end' : 'middle'} className="axis-label">{formatPrice(price, priceDigits)}</text>;
        })}

        <line x1={chart.midX} y1={PLOT_TOP - 8} x2={chart.midX} y2={PLOT_BOTTOM} className="mid-line" />
        <path d={chart.bidFill} fill="url(#bmtrade-depth-bid-gradient)" />
        <path d={chart.askFill} fill="url(#bmtrade-depth-ask-gradient)" />
        <path d={chart.bidLine} className="bid-line" />
        <path d={chart.askLine} className="ask-line" />

        {hovered && (
          <g className="depth-hover">
            <line x1={hovered.x} y1={PLOT_TOP} x2={hovered.x} y2={PLOT_BOTTOM} />
            <circle cx={hovered.x} cy={hovered.y} r="4" className={hovered.side} />
            <g transform={`translate(${hovered.x > 790 ? hovered.x - 172 : hovered.x + 10}, ${Math.max(PLOT_TOP, hovered.y - 48)})`}>
              <rect width="162" height="48" rx="4" />
              <text x="10" y="19">价格　{formatPrice(hovered.price, priceDigits)} {quoteAsset}</text>
              <text x="10" y="37">累计　{compactQuantity(hovered.cumulative)} {baseAsset}</text>
            </g>
          </g>
        )}

        <g className="bmtrade-depth-mid-label" transform={`translate(${chart.midX - 56}, ${PLOT_BOTTOM - 30})`}>
          <rect width="112" height="23" rx="3" />
          <text x="56" y="16" textAnchor="middle">{formatPrice(chart.normalizedMid, priceDigits)}</text>
        </g>
      </svg>
    </div>
  );
}
