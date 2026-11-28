import { Card, Page } from '@smartcredit/shared';
import { Link, useNavigate } from 'react-router';
import { orderPath } from './api';
import { OrderComposer } from './OrderComposer';

export function ShopPage() {
  const navigate = useNavigate();
  return <Page title='Оборудование для бизнеса' actions={<Link to='/sales/login'>Кабинет агента</Link>}>
    <Card title='Комплектация заказа'>
      <OrderComposer source='SHOP' onCreated={({ token }) => navigate(orderPath(token))} />
    </Card>
  </Page>;
}
