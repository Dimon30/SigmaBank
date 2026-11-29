import { Button } from '@alfalab/core-components-button';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ApiError, ErrorPlate, Loading, formatMoney, requestId, useAuth } from '@smartcredit/shared';
import { useCallback, useRef, useState } from 'react';
import { applicationOrderKey } from '../orderCheckout/api';
import { selectPurchase, usePurchaseOptions } from './api';
import { OptionCard } from './OptionCard';
import { PurchaseConversation } from './PurchaseConversation';
import './purchase-options.css';

interface Confirmation {
  revision: string;
  optionId: string;
  requestKey: string;
}

export function PurchaseOptions({ id, standalone = false }: { id: string; standalone?: boolean }) {
  const { api } = useAuth();
  const cache = useQueryClient();
  const { key, query } = usePurchaseOptions(id);
  const [chatOpen, setChatOpen] = useState(false);
  const chatButton = useRef<HTMLButtonElement>(null);
  const closeChat = () => {
    setChatOpen(false);
    requestAnimationFrame(() => chatButton.current?.focus());
  };
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null);
  const refreshOptions = useCallback(async () => {
    await cache.invalidateQueries({ queryKey: ['purchase-options'] });
  }, [cache]);
  const onAccessDenied = async () => {
    setChatOpen(false);
    setConfirmation(null);
    await cache.resetQueries({ queryKey: key, exact: true });
  };
  const select = useMutation({
    mutationFn: (choice: Confirmation) => selectPurchase(api, id, choice.revision, choice.optionId, choice.requestKey),
    onSuccess: async result => {
      setConfirmation(null);
      await cache.cancelQueries({ queryKey: key });
      cache.setQueryData(key, result);
      await Promise.all([key, applicationOrderKey(id), ['purchase-conversation'], ['shared-purchases'], ['sales-orders']]
        .map(queryKey => cache.invalidateQueries({ queryKey })));
    },
    onError: async error => {
      if (!(error instanceof ApiError)) return;
      if ([403, 404].includes(error.status)) {
        await onAccessDenied();
      } else if (error.status === 409) {
        setConfirmation(null);
        await refreshOptions();
      }
    },
  });
  if (!standalone && query.error instanceof ApiError && [403, 404].includes(query.error.status)) return null;
  if (query.error) return <div className='sc-stack'>
    <ErrorPlate error={query.error} title='Не удалось получить комплектации' />
    <div><Button view='secondary' size={32} onClick={() => void query.refetch()}>Повторить загрузку</Button></div>
  </div>;
  const data = query.data;
  if (!data) return <Loading text='Подбираем комплектации…' />;
  if (!data.available && !data.selectedId && !data.historyAvailable)
    return standalone ? <p>Для этой заявки подбор комплектации сейчас недоступен.</p> : null;
  const activeChoice = confirmation && data.revision === confirmation.revision && data.canSelect
    ? data.options.find(option => option.id === confirmation.optionId) : null;
  const selfFunded = data.mode === 'SELF_FUNDED';
  const title = selfFunded ? 'Покупка за свои средства' : 'Комплектации заказа';
  return <section aria-label={title} className='sc-stack purchase-options'>
    <div className='sc-row'>
      <h3>{title}</h3>
      {!chatOpen && (data.available || data.historyAvailable) && <Button ref={chatButton} view='secondary' size={40} onClick={() => {
        setConfirmation(null);
        setChatOpen(true);
      }}>
        {data.available ? 'Подобрать с интеллектуальным помощником' : 'Открыть переписку с интеллектуальным помощником'}
      </Button>}
    </div>
    {selfFunded && data.plannedOwnRub != null && <p>Ваши запланированные средства · {formatMoney(data.plannedOwnRub, 2)}</p>}
    {data.offerAmountRub != null && <p>Предложение банка · {formatMoney(data.offerAmountRub, 2)}</p>}
    {data.available && !selfFunded && !data.canSelect && <p>Вы можете обсудить варианты. Состав заказа подтверждает заявитель.</p>}
    {data.advice && <p role='status'>{data.advice}</p>}
    {chatOpen && <PurchaseConversation id={id} refreshOptions={refreshOptions} onAccessDenied={onAccessDenied} close={closeChat} />}
    <div className='purchase-grid'>{data.options.map(option =>
      <OptionCard key={option.id} option={option} selfFunded={selfFunded} selected={data.selectedId === option.id}
        canSelect={!selfFunded && data.canSelect && !!data.revision && !select.isPending}
        choose={() => {
          if (data.revision) {
            select.reset();
            setConfirmation({ revision: data.revision, optionId: option.id, requestKey: requestId() });
          }
        }} />)}</div>
    {activeChoice && confirmation && <section aria-label='Подтверждение комплектации' className='purchase-review sc-stack'>
      <h4>Подтвердите состав заказа</h4>
      <ul>{activeChoice.items.map(item => <li key={item.sku}>{item.name} · {item.quantity} шт.</li>)}</ul>
      <p>Итого {formatMoney(activeChoice.totalRub, 2)} · собственные средства {formatMoney(activeChoice.ownFundsRub, 2)}</p>
      <div className='sc-row'>
        <Button size={40} view='accent' loading={select.isPending} onClick={() => select.mutate(confirmation)}>Подтвердить комплектацию</Button>
        <Button size={40} view='secondary' disabled={select.isPending} onClick={() => setConfirmation(null)}>Отмена</Button>
      </div>
    </section>}
    {selfFunded && data.available && <p>Для уменьшения заказа согласуйте состав и новый счёт с продавцом.</p>}
    {select.error && <ErrorPlate error={select.error} title='Не удалось подтвердить комплектацию' />}
  </section>;
}
