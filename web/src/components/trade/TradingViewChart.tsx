import {
  CircleDot,
  Crosshair,
  GitBranch,
  Magnet,
  Minus,
  Ruler,
  Smile,
  SlidersHorizontal,
  TrendingUp,
  Type,
  ZoomIn,
} from 'lucide-react';
import { useMemo } from 'react';
import { formatPrice } from '@/services/market';

export const TRADE_TIMEFRAMES = ['分时', '1秒', '1分', '5分', '15分', '30分', '1小时', '4小时', '12小时', '1天'] as const;
export type TradeTimeframe = (typeof TRADE_TIMEFRAMES)[number];

type Candle = {
  id: number;
  open: number;
  close: number;
  high: number;
  low: number;
  volume: number;
};

type TradingViewChartProps = {
  currentPrice: number | null | undefined;
  priceDigits: number;
  symbol: string;
  timeframe: TradeTimeframe;
};

function seededNoise(seed: number) {
  const value = Math.sin(seed * 12.9898 + 78.233) * 43758.5453;
  return value - Math.floor(value);
}

function buildCandles(currentPrice: number, timeframe: TradeTimeframe): Candle[] {
  const count = 82;
  const timeframeSeed = [...timeframe].reduce((total, char) => total + char.charCodeAt(0), 0);
  const closes = Array.from({ length: count }, (_, index) => {
    const progress = index / (count - 1);
    const trend = -0.013 + progress * 0.013;
    const wave = Math.sin(index * 0.31 + timeframeSeed) * 0.0032 + Math.sin(index * 0.11) * 0.0018;
    const shock = (seededNoise(index + timeframeSeed) - 0.5) * 0.003;
    return currentPrice * (1 + trend + wave + shock);
  });
  closes[count - 1] = currentPrice;

  return closes.map((close, index) => {
    const open = index === 0 ? close * 1.0012 : closes[index - 1];
    const range = currentPrice * (0.0008 + seededNoise(index * 3 + timeframeSeed) * 0.0021);
    return {
      id: index,
      open,
      close,
      high: Math.max(open, close) + range,
      low: Math.min(open, close) - range * 0.85,
      volume: 0.18 + seededNoise(index * 5 + timeframeSeed) * 0.82,
    };
  });
}

function movingAverage(candles: Candle[], windowSize: number) {
  return candles.map((_, index) => {
    const start = Math.max(0, index - windowSize + 1);
    const values = candles.slice(start, index + 1);
    return values.reduce((total, candle) => total + candle.close, 0) / values.length;
  });
}

export function TradingViewChart({ currentPrice, priceDigits, symbol, timeframe }: TradingViewChartProps) {
  const chart = useMemo(() => {
    const reference = currentPrice && currentPrice > 0 ? currentPrice : 1845;
    const candles = buildCandles(reference, timeframe);
    const low = Math.min(...candles.map((candle) => candle.low));
    const high = Math.max(...candles.map((candle) => candle.high));
    const padding = (high - low) * 0.12;
    const domainLow = low - padding;
    const domainHigh = high + padding;
    const plotLeft = 88;
    const plotRight = 936;
    const plotTop = 112;
    const plotBottom = 386;
    const volumeTop = 414;
    const volumeBottom = 482;
    const x = (index: number) => plotLeft + (index / (candles.length - 1)) * (plotRight - plotLeft);
    const y = (price: number) => plotBottom - ((price - domainLow) / (domainHigh - domainLow)) * (plotBottom - plotTop);
    const pathFor = (values: number[]) => values.map((value, index) => `${index === 0 ? 'M' : 'L'}${x(index).toFixed(2)},${y(value).toFixed(2)}`).join(' ');
    const ma5 = movingAverage(candles, 5);
    const ma10 = movingAverage(candles, 10);
    const ma30 = movingAverage(candles, 30);
    return {
      candles,
      domainHigh,
      domainLow,
      ma5: ma5.at(-1),
      ma10: ma10.at(-1),
      ma30: ma30.at(-1),
      path5: pathFor(ma5),
      path10: pathFor(ma10),
      path30: pathFor(ma30),
      plotBottom,
      plotTop,
      volumeBottom,
      volumeTop,
      x,
      y,
    };
  }, [currentPrice, timeframe]);

  const last = chart.candles.at(-1);
  const candleChange = last ? last.close - last.open : 0;
  const candleChangePercent = last && last.open !== 0 ? candleChange / last.open * 100 : 0;
  const candleTone = candleChange >= 0 ? '#17b890' : '#f6465d';
  const compactTimeframe = timeframe.replace('小时', 'H').replace('分', '').replace('秒', 'S').replace('天', 'D');

  return (
    <div className="bmtrade-chart-wrap">
      <div className="bmtrade-chart-side-tools" aria-label="图表绘图工具">
        <button aria-label="十字光标"><Crosshair size={19} /></button>
        <button aria-label="趋势线"><TrendingUp size={19} /></button>
        <button aria-label="水平线"><Minus size={20} /></button>
        <button aria-label="参数线"><SlidersHorizontal size={19} /></button>
        <button aria-label="形态工具"><GitBranch size={19} /></button>
        <button aria-label="画笔"><CircleDot size={19} /></button>
        <button aria-label="文本"><Type size={19} /></button>
        <button aria-label="表情"><Smile size={19} /></button>
        <button aria-label="测量"><Ruler size={19} /></button>
        <button aria-label="放大"><ZoomIn size={19} /></button>
        <button aria-label="磁吸"><Magnet size={19} /></button>
      </div>
      <svg className="bmtrade-local-chart" viewBox="0 0 1000 500" preserveAspectRatio="none" role="img" aria-label={`${timeframe} 教学 K 线图`}>
        <rect width="1000" height="500" fill="#111315" />
        {[0, 1, 2, 3, 4].map((line) => {
          const y = chart.plotTop + line * ((chart.plotBottom - chart.plotTop) / 4);
          const price = chart.domainHigh - line * ((chart.domainHigh - chart.domainLow) / 4);
          return (
            <g key={`grid-${line}`}>
              <line x1="54" y1={y} x2="1000" y2={y} stroke="#252a31" strokeWidth="1" />
              <text x="948" y={y + 4} fill="#66707e" fontSize="10">{formatPrice(price, priceDigits)}</text>
            </g>
          );
        })}
        {[0, 1, 2, 3, 4, 5].map((line) => {
          const x = 88 + line * ((936 - 88) / 5);
          return <line key={`vertical-${line}`} x1={x} y1="26" x2={x} y2="488" stroke="#1e232a" strokeWidth="1" />;
        })}

        <text x="72" y="25" fill="#87919f" fontSize="13">{symbol}_SPOT · {compactTimeframe} · Youtiao CEX</text>
        <text x="72" y="49" fill="#87919f" fontSize="11">
          开=<tspan fill={candleTone}>{formatPrice(last?.open, priceDigits)}</tspan>
          <tspan>　高=</tspan><tspan fill={candleTone}>{formatPrice(last?.high, priceDigits)}</tspan>
          <tspan>　低=</tspan><tspan fill={candleTone}>{formatPrice(last?.low, priceDigits)}</tspan>
          <tspan>　收=</tspan><tspan fill={candleTone}>{formatPrice(last?.close, priceDigits)}</tspan>
          <tspan fill={candleTone}>　{candleChange >= 0 ? '+' : ''}{formatPrice(candleChange, priceDigits)} ({candleChangePercent >= 0 ? '+' : ''}{candleChangePercent.toFixed(2)}%)</tspan>
        </text>
        <text x="72" y="69" fill="#87919f" fontSize="11">MA 5 close 0　<tspan fill="#e6a23c">{formatPrice(chart.ma5, priceDigits)}</tspan></text>
        <text x="72" y="88" fill="#87919f" fontSize="11">MA 10 close 0　<tspan fill="#29a8df">{formatPrice(chart.ma10, priceDigits)}</tspan></text>
        <text x="72" y="107" fill="#87919f" fontSize="11">MA 30 close 0　<tspan fill="#ce65c2">{formatPrice(chart.ma30, priceDigits)}</tspan></text>

        <path d={chart.path30} fill="none" stroke="#ce65c2" strokeWidth="1.15" opacity="0.9" />
        <path d={chart.path10} fill="none" stroke="#29a8df" strokeWidth="1.1" opacity="0.9" />
        <path d={chart.path5} fill="none" stroke="#e6a23c" strokeWidth="1.1" opacity="0.9" />

        {chart.candles.map((candle) => {
          const x = chart.x(candle.id);
          const openY = chart.y(candle.open);
          const closeY = chart.y(candle.close);
          const highY = chart.y(candle.high);
          const lowY = chart.y(candle.low);
          const rising = candle.close >= candle.open;
          const color = rising ? '#17b890' : '#e9465d';
          return (
            <g key={candle.id}>
              <line x1={x} y1={highY} x2={x} y2={lowY} stroke={color} strokeWidth="1" />
              <rect x={x - 3.4} y={Math.min(openY, closeY)} width="6.8" height={Math.max(1.5, Math.abs(closeY - openY))} fill={color} />
              <rect x={x - 3.4} y={chart.volumeBottom - candle.volume * (chart.volumeBottom - chart.volumeTop)} width="6.8" height={candle.volume * (chart.volumeBottom - chart.volumeTop)} fill={color} opacity="0.48" />
            </g>
          );
        })}

        {last && (
          <g>
            <line x1="54" y1={chart.y(last.close)} x2="936" y2={chart.y(last.close)} stroke={candleTone} strokeDasharray="2 3" opacity="0.78" />
            <rect x="936" y={chart.y(last.close) - 10} width="64" height="20" fill={candleTone} />
            <text x="941" y={chart.y(last.close) + 4} fill="#ffffff" fontSize="10">{formatPrice(last.close, priceDigits)}</text>
          </g>
        )}

        <line x1="54" y1="401" x2="1000" y2="401" stroke="#252a31" />
        <text x="72" y="420" fill="#66707e" fontSize="10">成交量 (Volume) SMA　<tspan fill={candleTone}>{formatPrice((last?.volume ?? 0) * 1000, 1)}K</tspan></text>
        {['12:00', '18:00', '00:00', '06:00', '12:00', '18:00'].map((label, index) => (
          <text key={`${label}-${index}`} x={88 + index * ((936 - 88) / 5)} y="499" fill="#66707e" fontSize="10" textAnchor={index === 0 ? 'start' : index === 5 ? 'end' : 'middle'}>{label}</text>
        ))}
      </svg>
      <div className="bmtrade-chart-disclosure">基于 OKX 参考价生成的教学走势</div>
    </div>
  );
}
