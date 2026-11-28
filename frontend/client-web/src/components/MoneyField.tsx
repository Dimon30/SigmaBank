import { Input } from '@alfalab/core-components-input';
import { useEffect, useState } from 'react';
import { formatNumber, parseMoney } from '@smartcredit/shared';

/** Поле суммы: понимает «1 500 000», «1,5 млн», «500 тыс», показывает с разрядами. */
export function MoneyField({
  label,
  value,
  onChange,
  hint,
  error,
}: {
  label: string;
  value: number | null | undefined;
  onChange: (value: number | null) => void;
  hint?: string | undefined;
  error?: string | undefined;
}) {
  const [text, setText] = useState(value == null ? '' : formatNumber(value));
  useEffect(() => {
    if (parseMoney(text) !== (value ?? null)) setText(value == null ? '' : formatNumber(value));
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
      error={error}
      rightAddons={<span className='sc-muted'>₽</span>}
      onChange={(_, { value: next }) => {
        setText(next);
        onChange(parseMoney(next));
      }}
      onBlur={() => {
        const parsed = parseMoney(text);
        if (parsed != null) setText(formatNumber(parsed));
      }}
    />
  );
}
