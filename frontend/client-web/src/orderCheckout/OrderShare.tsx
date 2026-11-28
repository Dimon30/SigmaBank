import { Button } from '@alfalab/core-components-button';
import { useRef, useState } from 'react';
import { useHref } from 'react-router';
import { orderPath } from './api';

export function OrderShare({ token }: { token: string }) {
  const href = useHref(orderPath(token));
  const url = new URL(href, window.location.href).href;
  const [feedback, setFeedback] = useState('');
  const input = useRef<HTMLInputElement>(null);
  const copy = async () => {
    try { await navigator.clipboard.writeText(url); setFeedback('Ссылка на заказ скопирована'); }
    catch { input.current?.select(); setFeedback('Ссылка выделена. Скопируйте её вручную.'); }
  };
  return <div className='sc-stack'>
    <label className='order-field'>Ссылка на заказ
      <input ref={input} className='order-choice order-url' readOnly value={url} onFocus={(event) => event.target.select()} />
    </label>
    <div className='sc-row order-actions'>
      <Button size={32} view='secondary' onClick={() => void copy()}>Скопировать ссылку на заказ</Button>
      <span role='status'>{feedback}</span>
    </div>
  </div>;
}
