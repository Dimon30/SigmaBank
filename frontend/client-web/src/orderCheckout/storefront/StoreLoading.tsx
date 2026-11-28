import { Card, Loading } from '@smartcredit/shared';
import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { StoreHeader } from './StoreHeader';

type CheckoutLayoutProps = { merchantName?: string | undefined; pending: boolean; children: ReactNode };

export function StoreCheckoutLayout({ merchantName, pending, children }: CheckoutLayoutProps) {
  return <div className='storefront'>
    <StoreHeader name={merchantName} />
    <main className='store-wrap store-checkout'>
      <Link className='store-back' to='/shop'><span aria-hidden='true'>← </span>Вернуться к товару</Link>
      <h1>Комплектация заказа</h1>
      <Card>
        <div className={pending ? 'store-loading' : undefined} role={pending ? 'status' : undefined}>{children}</div>
      </Card>
    </main>
  </div>;
}

export function StoreLoading() {
  return <StoreCheckoutLayout pending><Loading text='Загружаем комплектацию…' /></StoreCheckoutLayout>;
}
