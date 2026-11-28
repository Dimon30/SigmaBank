import { Button } from '@alfalab/core-components-button';
import { ErrorPlate, Loading, Page } from '@smartcredit/shared';
import { Link, useParams } from 'react-router';
import { OrderInvoice, OrderSummary } from '../orderCheckout/OrderSummary';
import { useApplicationOrder } from '../orderCheckout/api';

export function PurchasePage() {
  const { id = '' } = useParams();
  const purchase = useApplicationOrder(id);
  if (purchase.isPending) return <Page title='Заказ'><Loading text='Загружаем заказ' /></Page>;
  if (purchase.error) return <Page title='Заказ'><div className='sc-stack'>
    <ErrorPlate title='Не удалось открыть заказ' error={purchase.error} />
    <div><Button view='secondary' size={40} onClick={() => void purchase.refetch()}>Повторить загрузку</Button></div>
    <Link to='/applications'>Мои заявки</Link>
  </div></Page>;
  const order = purchase.data?.order;
  if (!order) return <Page title='У этой заявки нет заказа'>
    <Link to={`/applications/${id}`}>Вернуться к заявке</Link>
  </Page>;
  return <Page title={`Оплата заказа ${order.number}`} actions={<Link to={`/applications/${id}`}>Открыть кредитную заявку</Link>}>
    <div className='sc-stack'>
      <OrderSummary order={order} />
      <OrderInvoice order={order} />
      <div><Button size={40} view='secondary' loading={purchase.isFetching} onClick={() => void purchase.refetch()}>
        Обновить статус оплаты
      </Button></div>
    </div>
  </Page>;
}
