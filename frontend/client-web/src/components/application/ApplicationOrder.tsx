import { Button } from '@alfalab/core-components-button';
import { Card, ErrorPlate, Fact, formatMoney, type ApplicationView } from '@smartcredit/shared';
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
  if (!purchase.data?.order) return null;
  const { order, ownFundsRub: contribution } = purchase.data;
  const totalKopecks = kopecks(order.totalRub);
  const originalPrincipal = contribution == null ? null : (totalKopecks - kopecks(contribution)) / 100;
  const changedDraft = app.status === 'DRAFT' && originalPrincipal != null && requestedAmount !== originalPrincipal;
  const offer = app.offer;
  const offerApplies = offer && ['APPROVED', 'COUNTER_OFFER', 'OFFER_ACCEPTED', 'SIGNED', 'ISSUED'].includes(app.status)
    && !(offer.presentation.expired && offer.state === 'ACTIVE');
  const availableKopecks = offerApplies && contribution != null ? kopecks(offer.amount) + kopecks(contribution) : null;
  const missing = availableKopecks == null ? null : Math.max(0, totalKopecks - availableKopecks) / 100;
  const path = `/purchases/${app.id}`;

  return <Card title={`Заказ ${order.number}`} aside={order.merchantName}>
    <ul className='sc-plain-list'>
      {order.items.map(item => <li key={item.sku}>{item.name} · {item.quantity} шт.</li>)}
    </ul>
    <div className='sc-facts'>
      <Fact label='Цена заказа'>{formatMoney(order.totalRub, 2)}</Fact>
      <Fact label='Собственные средства при расчёте'>{formatMoney(contribution, 2)}</Fact>
      {availableKopecks != null && <Fact label='Кредит и собственные средства'>{formatMoney(availableKopecks / 100, 2)}</Fact>}
    </div>
    {changedDraft && <p>
      По расчёту для заказа требовался кредит {formatMoney(originalPrincipal, 2)}. Проверьте изменённую сумму заявки перед отправкой.
    </p>}
    {missing != null && order.paymentStatus !== 'PAID' && <p>
      {missing > 0 ? `До полной цены заказа не хватает ${formatMoney(missing, 2)}.` : 'Предложение банка и собственные средства покрывают цену заказа.'}
    </p>}
    {order.paymentStatus === 'PAID' && <p>Магазин подтвердил получение оплаты.</p>}
    {offer && app.submittedAt && <Suspense fallback={null}><PurchaseOptions key={app.id} id={app.id} /></Suspense>}
    <Link to={path} onClick={async event => {
      if (!saveBeforeLeaving || event.button !== 0 || event.ctrlKey || event.metaKey || event.altKey || event.shiftKey) return;
      event.preventDefault();
      if (await saveBeforeLeaving()) navigate(path);
    }}>Вернуться к заказу {order.number}</Link>
  </Card>;
}
