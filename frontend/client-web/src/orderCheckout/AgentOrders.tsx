import { Button } from '@alfalab/core-components-button';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ApiError, Card, ErrorPlate, Fact, formatDateTime, formatMoney, unwrap, useAuth } from '@smartcredit/shared';
import { useState } from 'react';
import { referralsKey, type Referral, type ReferralPortfolio } from '../referrals/api';
import { formatCommission, stages, tariffText } from '../referrals/presentation';
import { type Order, salesOrdersKey } from './api';
import { OrderComposer } from './OrderComposer';
import { OrderShare } from './OrderShare';

const shopStages = {
  ...stages,
  INVITED: { title: 'Заказ создан', next: 'Покупатель выбирает способ оплаты.' },
  EXPIRED: { title: 'Срок оформления истёк', next: 'Покупатель может выбрать товар на витрине по актуальной цене.' },
  CLOSED: { ...stages.CLOSED, next: 'Покупатель может оплатить заказ по счёту.' },
};

function AgentOrder({ order, referral }: { order: Order; referral: Referral | undefined }) {
  const { api, user } = useAuth();
  const cache = useQueryClient();
  const [review, setReview] = useState<{ version: number; total: number } | null>(null);
  const share = useMutation({
    mutationFn: () => unwrap(api.POST('/api/v1/sales/orders/{id}/invitation', { params: { path: { id: order.id } } })),
  });
  const confirm = useMutation({
    mutationFn: (version: number) => unwrap(api.POST('/api/v1/sales/orders/{id}/payment-confirmation', {
      params: { path: { id: order.id } }, body: { compositionVersion: version },
    })),
    onError: error => {
      if (error instanceof ApiError && error.status === 409) {
        setReview(null);
        void cache.invalidateQueries({ queryKey: salesOrdersKey(user), exact: true });
      }
    },
    onSuccess: (updated) => {
      cache.setQueryData<Order[]>(salesOrdersKey(user), (orders) => orders?.map((item) => item.id === updated.id ? updated : item));
      void cache.invalidateQueries({ queryKey: salesOrdersKey(user), exact: true });
      setReview(null);
    },
  });
  const paid = order.paymentStatus === 'PAID';
  const expired = Date.parse(order.expiresAt) <= Date.now();
  const paidDirectly = paid && (referral?.stage === 'INVITED' || referral?.stage === 'EXPIRED');
  const canInvite = order.hasInvitation !== false && !paid && !expired && referral?.stage === 'INVITED';
  const stage = referral && (order.source === 'SHOP' ? shopStages : stages)[referral.stage];
  const nextStep = paid ? 'Продавец выполняет заказ.' : referral?.stage === 'ISSUED'
    ? 'Покупатель оплачивает заказ. Продавец подтверждает поступление.' : stage?.next ?? 'Проверьте поступление оплаты или обновите банковский этап.';
  return <li className='sc-stack'>
    <div className='sales-deal-heading'><strong>Заказ № {order.number}</strong>
      <span className={'sales-stage' + (paid ? ' sales-stage--issued' : '')}>{paid ? 'Оплачен' : 'Ожидаем оплату'}</span></div>
    <div>{order.items.map((item) => item.quantity + ' × ' + item.name).join(', ')}</div>
    <div className='sc-facts'>
      <Fact label='Стоимость заказа'>{formatMoney(order.totalRub)}</Fact>
      <Fact label='Источник'>{order.source === 'SHOP' ? 'Интернет-магазин' : order.hasInvitation === false ? 'Очная встреча' : 'Предложение агента'}</Fact>
      <Fact label='Банковский этап'>{paidDirectly ? 'Кредитная заявка не создавалась' : stage?.title ?? 'Загружаем этап'}</Fact>
      <Fact label='Оплата заказа'>{paid ? 'Оплачен' : 'Ожидаем оплату'}</Fact>
      <Fact label='Следующий шаг'>{nextStep}</Fact>
      <Fact label='Вознаграждение'>{referral?.rewardStatus === 'ACCRUED' && referral.rewardRub != null
        ? 'Начислено ' + formatCommission(referral.rewardRub)
        : referral?.rewardStatus === 'CANCELLED' ? 'Начисление отменено'
          : paidDirectly ? 'При прямой оплате комиссия не начисляется.'
          : referral ? tariffText(referral) + '. Начисление при заключении договора.' : 'Загружаем условия'}</Fact>
    </div>
    {!paid && <div className='sc-row'>
      {canInvite && !share.data && <Button size={32} view='secondary' loading={share.isPending}
        onClick={() => share.mutate()}>Получить ссылку на заказ</Button>}
      {!review && <Button size={32} view='secondary' onClick={() => {
        confirm.reset();
        setReview({ version: order.compositionVersion ?? 0, total: order.totalRub });
      }}>Подтвердить получение оплаты</Button>}
    </div>}
    {canInvite && share.data && <OrderShare token={share.data.token} />}
    {share.error && <ErrorPlate error={share.error} title='Не удалось получить ссылку на заказ' />}
    {review && !paid && <div className='sc-stack'>
      <p>Проверьте, что {formatMoney(review.total)} поступили по заказу № {order.number}.</p>
      <div className='sc-row'><Button size={32} view='accent' loading={confirm.isPending} onClick={() => confirm.mutate(review.version)}>Оплата получена</Button>
        <Button size={32} view='text' disabled={confirm.isPending} onClick={() => setReview(null)}>Отмена</Button></div>
    </div>}
    {confirm.error && <ErrorPlate error={confirm.error} title='Не удалось подтвердить поступление' />}
  </li>;
}

export function AgentOrders({ orders, referrals }: { orders: Order[]; referrals: Referral[] | undefined }) {
  const stageById = new Map(referrals?.map((r) => [r.id, r]));
  return <Card title='Заказы и заявки' aside={<span className='sales-count'>{orders.length}</span>}>
    {orders.length ? <ul className='referral-list'>{orders.map((order) =>
      <AgentOrder key={order.id} order={order} referral={stageById.get(order.id)} />)}</ul>
      : <p className='sc-muted'>Заказов нет. Создайте предложение клиенту или измените фильтры.</p>}
  </Card>;
}

export function AgentComposer({ portfolio }: { portfolio: ReferralPortfolio | undefined }) {
  const { user } = useAuth();
  const cache = useQueryClient();
  const [created, setCreated] = useState<{ order: Order; token: string } | null>(null);
  return <Card title='Предложить покупку клиенту'><div className='sc-stack'>
    {portfolio && <p>Ваш тариф — {tariffText(portfolio)}. Банк начислит вознаграждение при заключении кредитного договора.</p>}
    {created ? <>
      <strong>Заказ № {created.order.number} создан</strong>
      <div>Приглашение действительно до {formatDateTime(created.order.expiresAt)}.</div>
      <OrderShare token={created.token} />
      <div><Button view='secondary' size={40} onClick={() => setCreated(null)}>Подготовить следующий заказ</Button></div>
    </> : <OrderComposer source='AGENT' onCreated={(result) => {
      setCreated(result);
      void cache.invalidateQueries({ queryKey: salesOrdersKey(user), exact: true });
      void cache.invalidateQueries({ queryKey: referralsKey(user), exact: true });
    }} />}
  </div></Card>;
}
