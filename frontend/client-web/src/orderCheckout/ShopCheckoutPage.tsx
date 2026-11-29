import { Button } from '@alfalab/core-components-button';
import { ErrorPlate, Loading } from '@smartcredit/shared';
import { useLocation, useNavigate } from 'react-router';
import { orderPath, useCatalog } from './api';
import { OrderComposer } from './OrderComposer';
import { StoreCheckoutLayout } from './storefront/StoreLoading';

export function ShopCheckoutPage() {
  const catalog = useCatalog();
  const location = useLocation();
  const navigate = useNavigate();
  return <StoreCheckoutLayout merchantName={catalog.data?.merchantName} pending={catalog.isPending}>
    {catalog.isPending ? <Loading text='Загружаем комплектацию…' /> : catalog.error || !catalog.data ? <div className='sc-stack'>
      <ErrorPlate error={catalog.error} title='Не удалось загрузить каталог' />
      <Button view='secondary' onClick={() => void catalog.refetch()}>Повторить загрузку</Button>
    </div> : <OrderComposer key={location.key} catalog={catalog.data} onCreated={token => navigate(orderPath(token))} />}
  </StoreCheckoutLayout>;
}
