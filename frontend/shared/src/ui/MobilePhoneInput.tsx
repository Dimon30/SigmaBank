import { Input } from '@alfalab/core-components-input';
import { useLayoutEffect, useRef, type ComponentProps } from 'react';
import { formatMobilePhone } from '../format';

type Props = Omit<ComponentProps<typeof Input>, 'value' | 'onChange' | 'type' | 'inputMode'> & {
  value: string;
  onChange: (value: string) => void;
};

/** Keeps the country code and restores the caret when formatting an edit in the middle. */
export function MobilePhoneInput({ value, onChange, ...props }: Props) {
  const input = useRef<HTMLInputElement>(null);
  const caret = useRef<number | null>(null);
  const formatted = formatMobilePhone(value);
  useLayoutEffect(() => {
    if (caret.current !== null) {
      input.current?.setSelectionRange(caret.current, caret.current);
      caret.current = null;
    }
  });
  return <Input {...props} ref={input} type='tel' inputMode='tel' value={formatted}
    onSelect={(event) => {
      props.onSelect?.(event);
      const element = event.currentTarget;
      if ((element.selectionStart ?? 0) < 2) element.setSelectionRange(2, Math.max(2, element.selectionEnd ?? 2));
    }}
    onPaste={(event) => {
      props.onPaste?.(event);
      if (event.defaultPrevented) return;
      const pasted = event.clipboardData.getData('text');
      if (pasted.replace(/\D/g, '').length >= 10) {
        event.preventDefault();
        const result = formatMobilePhone(pasted);
        caret.current = result.length;
        onChange(result);
      }
    }}
    onKeyDown={(event) => {
      props.onKeyDown?.(event);
      const element = event.currentTarget;
      const start = element.selectionStart ?? 0;
      const end = element.selectionEnd ?? start;
      if (/^\d$/.test(event.key) && start < 2) element.setSelectionRange(2, Math.max(2, end));
      if (start === end && ((event.key === 'Backspace' && start <= 2) || (event.key === 'Delete' && start < 2))) event.preventDefault();
      // Backspace after a separator should remove the preceding digit in one press.
      if (event.key === 'Backspace' && start === end && start > 2 && /\D/.test(formatted[start - 1] ?? '')) {
        event.preventDefault();
        let index = start - 1;
        while (index > 1 && /\D/.test(formatted[index] ?? '')) index--;
        if (index > 1) {
          caret.current = index;
          onChange(formatMobilePhone(formatted.slice(0, index) + formatted.slice(index + 1)));
        }
      }
    }}
    onChange={(event, { value: next }) => {
      const position = event.target.selectionStart ?? next.length;
      const digitsBefore = next.slice(0, position).replace(/\D/g, '').length;
      const result = formatMobilePhone(next);
      let count = 0;
      caret.current = result.length;
      for (let index = 0; index < result.length; index++) {
        if (/\d/.test(result[index] ?? '')) count++;
        if (count >= digitsBefore) { caret.current = Math.max(2, index + 1); break; }
      }
      onChange(result);
    }} />;
}
