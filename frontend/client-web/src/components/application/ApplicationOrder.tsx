import { Button } from '@alfalab/core-components-button';
import { Card, ErrorPlate, Fact, Loading, formatMoney, type ApplicationView } from '@smartcredit/shared';
import { lazy, Suspense } from 'react';
import { Link, useNavigate } from 'react-router';
import { useApplicationOrder } from '../../orderCheckout/api';

const PurchaseOptions = lazy(() => import('../../purchaseOptions/PurchaseOptions').then(m => ({ default: m.PurchaseOptions })));

const kopecks = (rubles: number) => Math.round(rubles * 100);

interface Props {
  app: ApplicationView;
  requestedAmount?: number | null;
  saveBeforeLeaving?: () => Promise<boolean>;
}

export function ApplicationOrder({ app, requestedAmount = app.amount, saveBeforeLeaving }: Props) {
  const navigate = useNavigate();
  const purchase = useApplicationOrder(app.id);
  if (purchase.error) return <div className='sc-stack'>
    <ErrorPlate title='Не удалось загрузить данные заказа' error={purchase.error} />
    <div><Button size={32} view='secondary' onClick={() => void purchase.refetch()}>Загрузить заказ снова</Button></div>
  </div>;
  if (purchase.isPending && ['REJECTED', 'APPROVED', 'COUNTER_OFFER'].includes(app.status)) return <Loading text='Загружаем заказ…' />;
  if (!purchase.data?.order) return null;
  const { order, ownFundsRub: contribution } = purchase.data;
  const totalKopecks = kopecks(order.totalRub);
  const originalPrincipal = contribution == null ? null : (totalKopecks - kopecks(contribution)) / 100;
  const changedDraft = app.status === 'DRAFT' && originalPrincipal != null && requestedAmount !== originalPrincipal;
  const rejected = app.status === 'REJECTED';
  const offer = app.offer;
  const offerApplies = offer && ['APPROVED', 'COUNTER_OFFER', 'OFFER_ACCEPTED', 'SIGNED', 'ISSUED'].includes(app.status)
    && !(offer.presentation.expired && offer.state === 'ACTIVE');
  const creditRub = rejected ? 0 : offerApplies ? offer.amount : null;
  const availableKopecks = creditRub != null && contribution != null ? kopecks(creditRub) + kopecks(contribution) : null;
  const missing = availableKopecks == null ? null : Math.max(0, totalKopecks - availableKopecks) / 100;
  const path = `/purchases/${app.id}`;
  const atDecision = rejected || app.status === 'APPROVED' || app.status === 'COUNTER_OFFER';
  const options = (rejected || offer) && app.submittedAt && <Suspense fallback={<Loading text='Подбираем комплектации…' />}>
    <PurchaseOptions key={app.id} id={app.id} />
  </Suspense>;

  return <Card title={`Заказ ${order.number}`} aside={order.merchantName}>
    {atDecision && options}
    <ul className='sc-plain-list'>
      {order.items.map(item => <li key={item.sku}>{item.name} · {item.quantity} шт.</li>)}
    </ul>
    <div className='sc-facts'>
      <Fact label='Цена заказа'>{formatMoney(order.totalRub, 2)}</Fact>
      <Fact label='Собственные средства при расчёте'>{formatMoney(contribution, 2)}</Fact>
      {rejected && <Fact label='Одобрено по заявке'>{formatMoney(0)}</Fact>}
      {!rejected && availableKopecks != null && <Fact label='Кредит и собственные средства'>{formatMoney(availableKopecks / 100, 2)}</Fact>}
    </div>
    {changedDraft && <p>
      По расчёту для заказа требовался кредит {formatMoney(originalPrincipal, 2)}. Проверьте изменённую сумму заявки перед отправкой.
    </p>}
    {missing != null && order.paymentStatus !== 'PAID' && <p>
      {missing > 0 ? `До полной цены заказа не хватает ${formatMoney(missing, 2)}.`
        : rejected ? 'Ваших средств достаточно для оплаты полного заказа.' : 'Предложение банка и собственные средства покрывают цену заказа.'}
    </p>}
    {order.paymentStatus === 'PAID' && <p>Магазин подтвердил получение оплаты.</p>}
    {!atDecision && options}
    <Link to={path} onClick={async event => {
      if (!saveBeforeLeaving || event.button !== 0 || event.ctrlKey || event.metaKey || event.altKey || event.shiftKey) return;
      event.preventDefault();
      if (await saveBeforeLeaving()) navigate(path);
    }}>Вернуться к заказу {order.number}{rejected && order.paymentStatus !== 'PAID' ? ' для оплаты своими средствами' : ''}</Link>
  </Card>;
}
