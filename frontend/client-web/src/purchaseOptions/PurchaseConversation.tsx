import { Button } from '@alfalab/core-components-button';
import { Textarea } from '@alfalab/core-components-textarea';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ApiError, ErrorPlate, Loading, formatDateTime, requestId, useAuth } from '@smartcredit/shared';
import { useEffect, useRef, useState } from 'react';
import { sendMessage, useConversation } from './api';

export function PurchaseConversation({ id, refreshOptions, onAccessDenied, close }: {
  id: string; refreshOptions: () => Promise<void>; onAccessDenied: () => Promise<void>; close: () => void;
}) {
  const { api } = useAuth();
  const cache = useQueryClient();
  const { key, query } = useConversation(id);
  const [text, setText] = useState('');
  useEffect(() => {
    if (query.error instanceof ApiError && [403, 404].includes(query.error.status)) void onAccessDenied();
  }, [query.error, onAccessDenied]);
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => { heading.current?.focus(); }, []);
  const attempt = useRef<{ id: string; text: string; version: number } | null>(null);
  const lastVersion = useRef<number | undefined>(undefined);
  useEffect(() => {
    const version = query.data?.version;
    if (version == null) return;
    const previous = lastVersion.current;
    lastVersion.current = version;
    if (previous !== undefined && version !== previous) void refreshOptions();
  }, [query.data?.version, refreshOptions]);
  const send = useMutation({
    mutationFn: (body: { text: string; version: number; id: string }) =>
      sendMessage(api, id, body.text, body.version, body.id),
    onSuccess: async history => {
      attempt.current = null;
      setText('');
      await cache.cancelQueries({ queryKey: key });
      lastVersion.current = history.version;
      cache.setQueryData(key, history);
      void refreshOptions();
    },
    onError: async error => {
      if (!(error instanceof ApiError)) return;
      if ([403, 404].includes(error.status)) {
        attempt.current = null;
        await onAccessDenied();
      } else if (error.status === 409) {
        attempt.current = null;
        await Promise.all([query.refetch(), error.code === 'PURCHASE_CHANGED' && refreshOptions()]);
      }
    },
  });
  const history = query.data;
  const post = () => {
    const message = text.trim();
    if (!history?.writable || !message || send.isPending) return;
    if (attempt.current?.text !== message) attempt.current = { id: requestId(), text: message, version: history.version };
    send.mutate(attempt.current);
  };

  return <section className='purchase-chat sc-stack' aria-label='Интеллектуальный помощник'>
    <div className='sc-row'><h3 ref={heading} tabIndex={-1}>Интеллектуальный помощник</h3>
      <Button view='text' size={32} onClick={close}>Закрыть чат</Button>
    </div>
    <p className='sc-muted'>Переписка общая для уполномоченных представителей компании по этой заявке.</p>
    {query.error ? <><ErrorPlate error={query.error} title='Не удалось открыть переписку' />
      <Button size={32} view='secondary' onClick={() => void query.refetch()}>Повторить загрузку</Button></>
      : !history ? <Loading text='Загружаем историю…' /> : <>
        <ol className='purchase-messages' aria-label='История переписки'>{history.messages.map(message =>
          <li key={message.id} data-author={message.role}>
            <strong>{message.authorName}</strong> <small>{formatDateTime(message.createdAt)}</small>
            <p>{message.text}</p>
            {message.stale && message.role === 'ASSISTANT' && <small>Условия изменились</small>}
          </li>)}</ol>
        {history.writable ? <form className='sc-stack' onSubmit={event => { event.preventDefault(); post(); }}>
          <Textarea aria-label='Что важно сохранить в заказе?' label='Что важно сохранить в заказе?' maxLength={1000} allowOverflow={false} showCounter value={text} disabled={send.isPending}
            onChange={event => { setText(event.target.value); send.reset(); }} />
          <div><Button type='submit' view='accent' size={40} loading={send.isPending} disabled={!text.trim()}>
            Отправить сообщение</Button></div>
          {send.error && <ErrorPlate error={send.error} title='Не удалось отправить сообщение' />}
        </form> : <p className='sc-muted'>Переписка доступна для просмотра.</p>}
      </>}
  </section>;
}
