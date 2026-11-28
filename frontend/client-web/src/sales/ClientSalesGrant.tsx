import { displayAmount } from './terms';
import { Button } from '@alfalab/core-components-button';
import { Textarea } from '@alfalab/core-components-textarea';
import { Card, ErrorPlate, Fact, formatDate, formatMonths, unwrap, useAuth, type ApplicationView } from '@smartcredit/shared';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { AgentPicker } from './AgentPicker';
import { useClientGrant } from './api';

type GrantAction = { type: 'connect'; login: string } | { type: 'revoke' } | { type: 'return'; comment: string };

export function ClientSalesGrant({ app, saveFirst }: { app: ApplicationView; saveFirst?: () => Promise<number | null> }) {
  const { api } = useAuth();
  const cache = useQueryClient();
  const state = useClientGrant(app.id);
  const [comment, setComment] = useState('');
  const draft = app.status === 'DRAFT';
  const grant = state.data?.grant;
  const grantVersion = state.data?.version;
  useEffect(() => {
    if (grantVersion != null && grantVersion > app.version) {
      void cache.invalidateQueries({ queryKey: ['application', app.id] });
    }
  }, [app.id, app.version, cache, grantVersion]);

  const action = useMutation({
    mutationFn: async (choice: GrantAction) => {
      const params = { path: { id: app.id } };
      if (choice.type === 'revoke') return unwrap(api.DELETE('/api/v1/client/applications/{id}/sales-agent', { params }));
      const version = saveFirst ? await saveFirst() : app.version;
      if (version == null) throw new Error('Сначала сохраните изменения в черновике.');
      if (choice.type === 'return') {
        return unwrap(api.POST('/api/v1/client/applications/{id}/sales-agent/return', { params, body: { version, comment: choice.comment } }));
      }
      return unwrap(api.POST('/api/v1/client/applications/{id}/sales-agent', { params, body: { login: choice.login } }));
    },
    onSuccess: (result) => {
      cache.setQueryData(['sales-grant', app.id], result);
      setComment('');
    },
    onSettled: async () => {
      await Promise.all([
        cache.invalidateQueries({ queryKey: ['application', app.id] }),
        cache.invalidateQueries({ queryKey: ['sales-grant', app.id] }),
      ]);
    },
  });

  if (!state.data && state.isPending) return null;
  if (state.error) return <Card title='Доступ агента по продажам'><ErrorPlate error={state.error} />
    <Button view='secondary' size={40} onClick={() => void state.refetch()}>Повторить загрузку</Button></Card>;
  if (!grant && !draft) return null;
  return <Card className='sales-grant' title={grant ? 'Агент по продажам · ' + grant.agentName : 'Помощь агента по продажам'}>
    <div className='sc-stack'>
      {!grant && <AgentPicker busy={action.isPending} onConnect={(login) => action.mutate({ type: 'connect', login })} />}
      {grant && <>
        <div>Доступ к заявке до {formatDate(grant.expiresAt)}.</div>
        {draft && (grant.phase === 'REVIEW' ? <>
          <strong>Черновик подготовлен. Проверьте условия перед отправкой.</strong>
          <div className='sc-facts'>
            <Fact label='Сумма'>{displayAmount(app.amount)}</Fact>
            <Fact label='Срок'>{formatMonths(app.termMonths)}</Fact>
            <Fact label='Описание цели'>{app.purposeDescription}</Fact>
          </div>
          <Textarea block aria-label='Комментарий для доработки' label='Комментарий для доработки' value={comment} maxLength={2000}
            disabled={action.isPending} onChange={(_, { value }) => setComment(value)} />
          <div><Button view='secondary' size={40} disabled={!comment.trim() || action.isPending || grantVersion !== app.version}
            onClick={() => action.mutate({ type: 'return', comment: comment.trim() })}>Вернуть на доработку</Button></div>
        </> : <p>Агент готовит черновик. Вы можете заполнить остальные разделы и приложить документы. Когда агент передаст черновик, проверьте его и отправьте заявку. Чтобы отправить заявку самостоятельно сейчас, отзовите доступ.</p>)}
        {draft && grant.comment && <Fact label='Ваш комментарий'>{grant.comment}</Fact>}
        <div><Button view='text' size={40} disabled={action.isPending} onClick={() => action.mutate({ type: 'revoke' })}>Отозвать доступ</Button></div>
      </>}
      {action.error && <ErrorPlate error={action.error} title='Не удалось изменить доступ к заявке' />}
    </div>
  </Card>;
}
