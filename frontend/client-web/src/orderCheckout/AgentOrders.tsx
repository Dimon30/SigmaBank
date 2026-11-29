import { Button } from '@alfalab/core-components-button';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Card, ErrorPlate, Fact, formatMoney, unwrap, useAuth } from '@smartcredit/shared';
import { useState } from 'react';
import { referralsKey, type Referral, type ReferralPortfolio } from '../referrals/api';
import { isDirectOrderPayment } from '../referrals/analytics';
import { formatCommission, stages, tariffText } from '../referrals/presentation';
import { createAgentOrder, type Order, salesOrdersKey } from './api';
import { OrderComposer } from './OrderComposer';

const paymentInstruction = 'После поступления денег подтвердите оплату в карточке заказа.';
const orderStages = {
  ...stages,
  INVITED: { title: 'Заказ создан', next: paymentInstruction },
  EXPIRED: { title: 'Срок оформления истёк', next: 'Покупатель может выбрать товар на витрине по актуальной цене.' },
  ISSUED: { ...stages.ISSUED, next: 'Покупатель оплачивает заказ. Продавец подтверждает поступление.' },
  CLOSED: { ...stages.CLOSED, next: 'Покупатель может оплатить заказ по счёту.' },
};

function AgentOrder({ order, referral }: { order: Order; referral: Referral | undefined }) {
  const { api, user } = useAuth();
  const cache = useQueryClient();
  const [confirming, setConfirming] = useState(false);
  const confirm = useMutation({
    mutationFn: () => unwrap(api.POST('/api/v1/sales/orders/{id}/payment-confirmation', { params: { path: { id: order.id } } })),
    onSuccess: (updated) => {
      cache.setQueryData<Order[]>(salesOrdersKey(user), (orders) => orders?.map((item) => item.id === updated.id ? updated : item));
      cache.setQueryData<ReferralPortfolio>(referralsKey(user), (portfolio) => portfolio && {
        ...portfolio, items: portfolio.items.map((item) => item.id === updated.id
          ? { ...item, orderPaid: updated.paymentStatus === 'PAID' } : item),
      });
      void cache.invalidateQueries({ queryKey: salesOrdersKey(user), exact: true });
      void cache.invalidateQueries({ queryKey: referralsKey(user), exact: true });
      setConfirming(false);
    },
  });
  const paid = order.paymentStatus === 'PAID' || referral?.orderPaid === true;
  const paidDirectly = referral && isDirectOrderPayment({ stage: referral.stage, orderPaid: paid });
  const stage = referral && orderStages[referral.stage];
  const nextStep = paid ? 'Продавец выполняет заказ.' : stage?.next ?? 'Проверьте поступление оплаты или обновите банковский этап.';
  return <li className='sc-stack'>
    <div className='sales-deal-heading'><strong>Заказ № {order.number}</strong>
      <span className={'sales-stage' + (paid ? ' sales-stage--issued' : '')}>{paid ? 'Оплачен' : 'Ожидаем оплату'}</span></div>
    <div>{order.items.map((item) => item.quantity + ' × ' + item.name).join(', ')}</div>
    <div className='sc-facts'>
      <Fact label='Стоимость заказа'>{formatMoney(order.totalRub)}</Fact>
      <Fact label='Источник'>{order.source === 'SHOP' ? 'Интернет-магазин' : 'Заказ агента'}</Fact>
      <Fact label='Банковский этап'>{paidDirectly ? 'Кредитная заявка не создавалась' : stage?.title ?? 'Загружаем этап'}</Fact>
      <Fact label='Оплата заказа'>{paid ? 'Оплачен' : 'Ожидаем оплату'}</Fact>
      <Fact label='Следующий шаг'>{nextStep}</Fact>
      <Fact label='Вознаграждение'>{referral?.rewardStatus === 'ACCRUED' && referral.rewardRub != null
        ? 'Начислено ' + formatCommission(referral.rewardRub)
        : paidDirectly ? 'При прямой оплате комиссия не начисляется.'
          : referral?.rewardStatus === 'CANCELLED' ? 'Начисление отменено'
          : referral ? tariffText(referral) + '. Начисление при заключении договора.' : 'Загружаем условия'}</Fact>
    </div>
    {!paid && !confirming && <div className='sc-row'>
      <Button size={32} view='secondary' onClick={() => setConfirming(true)}>Подтвердить получение оплаты</Button>
    </div>}
    {confirming && !paid && <div className='sc-stack'>
      <p>Проверьте, что {formatMoney(order.totalRub)} поступили по заказу № {order.number}.</p>
      <div className='sc-row'><Button size={32} view='accent' loading={confirm.isPending} onClick={() => confirm.mutate()}>Оплата получена</Button>
        <Button size={32} view='text' disabled={confirm.isPending} onClick={() => setConfirming(false)}>Отмена</Button></div>
      {confirm.error && <ErrorPlate error={confirm.error} title='Не удалось подтвердить поступление' />}
    </div>}
  </li>;
}

export function AgentOrders({ orders, referrals }: { orders: Order[]; referrals: Referral[] | undefined }) {
  const stageById = new Map(referrals?.map((r) => [r.id, r]));
  return <Card title='Заказы и заявки' aside={<span className='sales-count'>{orders.length}</span>}>
    {orders.length ? <ul className='referral-list'>{orders.map((order) =>
      <AgentOrder key={order.id} order={order} referral={stageById.get(order.id)} />)}</ul>
      : <p className='sc-muted'>Заказов нет. Создайте заказ или измените фильтры.</p>}
  </Card>;
}

export function AgentComposer() {
  const { user } = useAuth();
  const cache = useQueryClient();
  const [created, setCreated] = useState<Order | null>(null);
  return <Card title='Новый заказ магазина'><div className='sc-stack'>
    {created ? <>
      <div role='status'><strong>Заказ № {created.number} создан</strong></div>
      <div>{paymentInstruction}</div>
      <div><Button view='secondary' size={40} onClick={() => setCreated(null)}>Подготовить следующий заказ</Button></div>
    </> : <OrderComposer source='AGENT' createOrder={createAgentOrder} onCreated={(order) => {
      setCreated(order);
      void cache.invalidateQueries({ queryKey: salesOrdersKey(user), exact: true });
      void cache.invalidateQueries({ queryKey: referralsKey(user), exact: true });
    }} />}
  </div></Card>;
}
