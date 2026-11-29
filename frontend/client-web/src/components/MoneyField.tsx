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
  allowNegative = false,
  onValidationChange,
}: {
  label: string;
  value: number | null | undefined;
  onChange: (value: number | null) => void;
  hint?: string | undefined;
  error?: string | undefined;
  allowNegative?: boolean;
  onValidationChange?: (message: string | undefined) => void;
}) {
  const parse = (raw: string) => allowNegative && raw.trim().startsWith('-')
    ? (() => { const amount = parseMoney(raw.trim().slice(1)); return amount == null ? null : -amount; })()
    : parseMoney(raw);
  const focused = useRef(false);
  const [text, setText] = useState(value == null ? '' : formatNumber(value));
  const invalid = text.trim() && parse(text) == null ? (allowNegative ? 'Введите сумму, например 1 500 000 или -50 000' : 'Введите неотрицательную сумму, например 1 500 000') : undefined;
  useEffect(() => {
    if (!focused.current && parse(text) !== (value ?? null)) setText(value == null ? '' : formatNumber(value));
    // текст синхронизируется только при внешнем изменении значения
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [value]);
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
        if (parsed != null) setText(formatNumber(parsed));
      }}
    />
  );
}
