import { Input } from '@alfalab/core-components-input';
import { useEffect, useRef, useState } from 'react';
import { formatNumber, parseMoney } from '@smartcredit/shared';

/** Поле суммы: понимает «1 500 000», «1,5 млн», «500 тыс», показывает с разрядами. */
export function MoneyField({
  label,
  value,
  onChange,
  hint,
  error,
  precision = 0,
  allowNegative = false,
  onValidationChange,
}: {
  label: string;
  value: number | null | undefined;
  onChange: (value: number | null) => void;
  hint?: string | undefined;
  error?: string | undefined;
  precision?: 0 | 2;
  allowNegative?: boolean;
  onValidationChange?: (message: string | undefined) => void;
}) {
  const parse = (raw: string) => {
    const negative = allowNegative && raw.trim().startsWith('-');
    const amount = parseMoney(negative ? raw.trim().slice(1) : raw, precision);
    return negative && amount !== null ? -amount : amount;
  };
  const focused = useRef(false);
  const [text, setText] = useState(value == null ? '' : formatNumber(value, precision));
  const invalid = text.trim() && parse(text) == null ? (allowNegative ? 'Введите сумму, например 1 500 000 или -50 000' : 'Введите неотрицательную сумму, например 1 500 000') : undefined;
  useEffect(() => {
    if (!focused.current && parse(text) !== (value ?? null)) setText(value == null ? '' : formatNumber(value, precision));
    // текст синхронизируется только при внешнем изменении значения
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [value, precision]);
  return (
    <Input
      label={label}
      block
      inputMode='decimal'
      value={text}
      hint={error ? undefined : hint}
      error={invalid || error}
      rightAddons={<span className='sc-muted'>₽</span>}
      onChange={(_, { value: next }) => {
        setText(next);
        const parsed = parse(next);
        onValidationChange?.(next.trim() && parsed == null ? 'Введите корректную сумму' : undefined);
        onChange(parsed);
      }}
      onFocus={() => { focused.current = true; }}
      onBlur={() => {
        focused.current = false;
        const parsed = parse(text);
        if (parsed != null) setText(formatNumber(parsed, precision));
      }}
    />
  );
}
