import { useNavigate } from 'react-router';
import { createShopOrder, orderPath, useCatalog } from './api';
import { OrderComposer } from './OrderComposer';
import { StoreCheckoutLayout } from './storefront/StoreLoading';

export function ShopCheckoutPage() {
  const catalog = useCatalog();
  const navigate = useNavigate();
  return <StoreCheckoutLayout merchantName={catalog.data?.merchantName} pending={catalog.isPending}>
    <OrderComposer source='SHOP' createOrder={createShopOrder} onCreated={({ token }) => navigate(orderPath(token))} />
  </StoreCheckoutLayout>;
}
