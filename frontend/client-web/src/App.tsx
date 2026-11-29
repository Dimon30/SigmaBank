import { lazy, Suspense, useEffect } from 'react';
import { Route, Routes, useLocation } from 'react-router';
import { Loading } from '@smartcredit/shared';
import { ShopPage } from './orderCheckout/ShopPage';
import { StoreLoading } from './orderCheckout/storefront/StoreLoading';

const CabinetRoutes = lazy(() => import('./CabinetRoutes'));
const ShopCheckoutPage = lazy(() =>
  import('./orderCheckout/ShopCheckoutPage').then((module) => ({ default: module.ShopCheckoutPage })),
);

const PAGE_TITLES: Record<string, string> = {
  '/profile': 'Мой профиль', '/login': 'Вход в кабинет', '/register': 'Регистрация в SigmaBank', '/credit': 'Подобрать кредит',
  '/shop': 'Магазин оборудования', '/shop/checkout': 'Комплектация заказа', '/company': 'Компания', '/applications': 'Мои заявки',
};

function pageTitle(pathname: string): string {
  if (pathname.startsWith('/orders/') || pathname.startsWith('/purchases/')) return 'Заказ оборудования';
  if (pathname.startsWith('/referral/')) return 'Приглашение на кредит';
  if (pathname.startsWith('/sales')) return 'Кабинет агента по продажам';
  if (pathname.startsWith('/applications/')) return 'Заявка';
  return PAGE_TITLES[pathname] ?? 'Кредитный кабинет';
}

export function App() {
  const { pathname } = useLocation();
  useEffect(() => {
    document.title = pageTitle(pathname) + ' — SigmaBank';
  }, [pathname]);

  return (
    <Routes>
      <Route path='/shop' element={<ShopPage />} />
      <Route path='/shop/checkout' element={
        <Suspense fallback={<StoreLoading />}>
          <ShopCheckoutPage />
        </Suspense>
      } />
      <Route path='*' element={
        <Suspense fallback={<Loading fullscreen text='Загружаем страницу…' />}>
          <CabinetRoutes />
        </Suspense>
      } />
    </Routes>
  );
}
