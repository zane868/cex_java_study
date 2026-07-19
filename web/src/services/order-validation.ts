export type OrderValidationInput = {
  baseAsset: string;
  baseBalance: number;
  orderType: 'LIMIT' | 'MARKET';
  price: string;
  priceDigits: number;
  quantity: string;
  quantityDigits: number;
  quoteAsset: string;
  quoteBalance: number;
  referencePrice: number | null | undefined;
  side: 'buy' | 'sell';
  symbol: string;
  supportedSymbols: readonly string[];
};

export type OrderValidationResult = {
  error: string | null;
  estimatedAmount: number | null;
  normalizedPrice: string | null;
  normalizedQuantity: string | null;
  priceError: string | null;
  quantityError: string | null;
  valid: boolean;
};

const DECIMAL_PATTERN = /^\d+(?:\.\d+)?$/;
const MAX_ORDER_VALUE = 1_000_000_000_000;
const MIN_NOTIONAL = 1;

function validateDecimal(value: string, label: string, digits: number) {
  const normalized = value.trim();
  if (!normalized) {
    return { error: `请输入${label}`, number: null, normalized: null };
  }
  if (!DECIMAL_PATTERN.test(normalized)) {
    return { error: `${label}只能输入正数和小数点`, number: null, normalized: null };
  }
  const fractionDigits = normalized.split('.')[1]?.length ?? 0;
  if (fractionDigits > digits) {
    return { error: `${label}最多支持 ${digits} 位小数`, number: null, normalized: null };
  }
  const number = Number(normalized);
  if (!Number.isFinite(number) || number <= 0) {
    return { error: `${label}必须大于 0`, number: null, normalized: null };
  }
  if (number > MAX_ORDER_VALUE) {
    return { error: `${label}超过单笔上限`, number: null, normalized: null };
  }
  return { error: null, number, normalized };
}

export function validateOrder(input: OrderValidationInput): OrderValidationResult {
  const quantity = validateDecimal(input.quantity, '数量', input.quantityDigits);
  const price = input.orderType === 'LIMIT'
    ? validateDecimal(input.price, '价格', input.priceDigits)
    : { error: null, number: input.referencePrice ?? null, normalized: null };

  let error: string | null = null;
  if (!input.supportedSymbols.includes(input.symbol)) {
    error = '当前交易对暂不支持下单';
  } else if (input.orderType === 'MARKET' && (price.number == null || price.number <= 0)) {
    error = '盘口暂无对手价，暂不能提交市价单';
  }

  const estimatedAmount = price.number != null && quantity.number != null
    ? price.number * quantity.number
    : null;
  if (!error && estimatedAmount != null && estimatedAmount < MIN_NOTIONAL) {
    error = `单笔交易额不能低于 ${MIN_NOTIONAL} ${input.quoteAsset}`;
  }
  if (!error && input.side === 'buy' && estimatedAmount != null && estimatedAmount > input.quoteBalance + 1e-8) {
    error = `${input.quoteAsset} 可用余额不足`;
  }
  if (!error && input.side === 'sell' && quantity.number != null && quantity.number > input.baseBalance + 1e-8) {
    error = `${input.baseAsset} 可用余额不足`;
  }

  const priceError = input.orderType === 'LIMIT' ? price.error : null;
  const quantityError = quantity.error;
  return {
    error,
    estimatedAmount,
    normalizedPrice: price.normalized,
    normalizedQuantity: quantity.normalized,
    priceError,
    quantityError,
    valid: !error && !priceError && !quantityError,
  };
}
