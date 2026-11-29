import { Button } from '@alfalab/core-components-button';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { requestId, Card, ErrorPlate, formatDateTime, unwrap, useAuth } from '@smartcredit/shared';
import { useEffect, useRef, useState } from 'react';
import { useHref } from 'react-router';
import { referralNumber, tariffText } from './presentation';
import { referralsKey, type ReferralPortfolio } from './api';

function loadKey(storageKey: string) {
  try { return sessionStorage.getItem(storageKey); } catch { return null; }
}

function saveKey(storageKey: string, value: string | null) {
  try {
    if (value) sessionStorage.setItem(storageKey, value);
    else sessionStorage.removeItem(storageKey);
  } catch { /* В приватном режиме ключ живёт до закрытия формы. */ }
}

function ReferralLink({ token, expiresAt }: { token: string; expiresAt: string }) {
  const href = useHref('/referral/' + encodeURIComponent(token));
  const url = new URL(href, window.location.href).href;
  const [feedback, setFeedback] = useState('');
  const input = useRef<HTMLInputElement>(null);
  useEffect(() => setFeedback(''), [token]);
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(url);
      setFeedback('Ссылка скопирована');
    } catch {
      input.current?.focus();
      input.current?.select();
      setFeedback('Ссылка выделена. Скопируйте её вручную.');
    }
  };
  return <div className='sc-stack'>
    <label className='referral-link'>Ссылка для клиента
      <input ref={input} readOnly value={url} aria-label='Ссылка для клиента' onFocus={(event) => event.target.select()} />
    </label>
    <div>Отправьте ссылку одному клиенту до {formatDateTime(expiresAt)}.</div>
    <div className='sc-row'><Button view='accent' onClick={() => void copy()}>Скопировать ссылку</Button>
      <span role='status'>{feedback}</span></div>
  </div>;
}

export function CreateReferral({ portfolio }: { portfolio: ReferralPortfolio | undefined }) {
  const { api, user } = useAuth();
  const cache = useQueryClient();
  const storageKey = 'sc-referral-create:' + user?.id;
  const [key, setKey] = useState(() => loadKey(storageKey));
  const create = useMutation({
    mutationFn: (requestKey: string) => unwrap(api.POST('/api/v1/sales/referrals', {
      params: { header: { 'Idempotency-Key': requestKey } },
    })),
    onSuccess: () => void cache.invalidateQueries({ queryKey: referralsKey(user), exact: true }),
  });
  const run = (requestKey: string) => {
    setKey(requestKey);
    saveKey(storageKey, requestKey);
    create.mutate(requestKey);
  };
  const invitation = create.data;
  const stage = portfolio?.items.find((entry) => entry.id === invitation?.id)?.stage;
  const live = invitation && Date.parse(invitation.expiresAt) > Date.now() && (!stage || stage === 'INVITED');
  return <Card title='Пригласить клиента'>
    <div className='sc-stack'>
      {!invitation && portfolio && <div>Тариф новых приглашений — {tariffText(portfolio)}. Начисление при заключении договора.</div>}
      {invitation && <strong>Приглашение № {referralNumber(invitation.id)}</strong>}
      {invitation && !live && <p>Ссылка уже использована или срок приглашения истёк.</p>}
      {live && <>
        <div>Тариф этого приглашения — {tariffText(invitation)}. Начисление при заключении договора.</div>
        <ReferralLink key={invitation.id} token={invitation.token} expiresAt={invitation.expiresAt} />
      </>}
      {create.error && <ErrorPlate error={create.error} title='Не удалось получить ссылку' />}
      <div className='sc-row'>
        {key && !invitation && <Button view='secondary' loading={create.isPending} onClick={() => run(key)}>Восстановить ссылку</Button>}
        <Button view={invitation ? 'secondary' : 'accent'} disabled={create.isPending}
          onClick={() => run(requestId())}>{invitation ? 'Создать ещё одно приглашение' : 'Создать приглашение'}</Button>
      </div>
    </div>
  </Card>;
}
