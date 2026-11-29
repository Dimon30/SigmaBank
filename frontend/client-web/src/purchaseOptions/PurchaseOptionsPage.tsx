import { Card, Page } from '@smartcredit/shared';
import { Link, useParams } from 'react-router';
import { PurchaseOptions } from './PurchaseOptions';

export function PurchaseOptionsPage() {
  const { id = '' } = useParams();
  return <Page title='Подбор по заказу' actions={<Link to='/applications'>Мои заявки</Link>}>
    <Card><PurchaseOptions key={id} id={id} standalone /></Card>
  </Page>;
}
