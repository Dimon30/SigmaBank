import { Typography } from '@alfalab/core-components-typography';
import { Link, Navigate, Outlet, Route, Routes, useLocation } from 'react-router';
import { lazy, Suspense, useEffect, useLayoutEffect, useRef } from 'react';
import { CabinetHeader } from './components/CabinetHeader';
import { Loading, LoginScreen, RequireAuth, ThemeButton, useAuth, useEventStream } from '@smartcredit/shared';
import { ApplicationPage } from './pages/ApplicationPage';
import { ApplicationsPage } from './pages/ApplicationsPage';
import { CompanyPage } from './pages/CompanyPage';
import { CreditPage } from './pages/CreditPage';
import { HomePage } from './pages/HomePage';
import { RegisterPage } from './pages/RegisterPage';

const SalesWorkspace = lazy(() => import('./referrals/SalesWorkspace').then((module) => ({ default: module.SalesWorkspace })));

const InvitationPage = lazy(() => import('./referrals/InvitationPage').then((module) => ({ default: module.InvitationPage })));

const ShopPage = lazy(() => import('./orderCheckout/ShopPage').then((module) => ({ default: module.ShopPage })));
const ShopCheckoutPage = lazy(() => import('./orderCheckout/ShopPage').then((module) => ({ default: module.ShopCheckoutPage })));
const OrderCheckoutPage = lazy(() => import('./orderCheckout/OrderCheckoutPage').then((module) => ({ default: module.OrderCheckoutPage })));
const PurchasePage = lazy(() => import('./pages/PurchasePage').then((module) => ({ default: module.PurchasePage })));

function Shell() {
  const { token } = useAuth();
  const location = useLocation();
  const positions = useRef(new Map<string, number>());
  useLayoutEffect(() => {
    const key = location.key;
    window.scrollTo({ top: positions.current.get(key) ?? 0, behavior: 'instant' });
    const heading = document.querySelector<HTMLElement>('main h1');
    if (heading) { heading.tabIndex = -1; heading.focus({ preventScroll: true }); }
    const save = () => positions.current.set(key, window.scrollY);
    addEventListener('scroll', save, { passive: true });
    return () => removeEventListener('scroll', save);
  }, [location.key]);
  const live = useEventStream(token);
  return (
    <>
      <CabinetHeader live={live} />
      <div className='sigma-route' key={location.pathname}><Outlet /></div>
      <footer className='sigma-footer'><Link to='/'>SigmaBank © 2026</Link><span>Кредитный кабинет для бизнеса</span><Link to='/applications'>Мои заявки ↗</Link></footer>
    </>
  );
}

const PAGE_TITLES: Record<string, string> = {
  '/login': 'Вход в кабинет', '/register': 'Регистрация в SigmaBank', '/credit': 'Подобрать кредит',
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
  const { user } = useAuth();
  const salesPage = user?.role === 'SALES_AGENT' ? <Suspense fallback={<Loading />}><SalesWorkspace /></Suspense> : <Navigate to={user ? '/' : '/sales/login'} replace />;
  useEffect(() => {
    const title = pageTitle(pathname);
    document.title = title + ' — SigmaBank';
  }, [pathname]);
  return (
    <>
    {!['/shop', '/shop/checkout'].includes(pathname) && <div className='sigma-public-theme'><ThemeButton /></div>}
    <Routes>
      <Route
        path='/login'
        element={
          <LoginScreen
            product='Кредитный кабинет'
            title='Вход в кредитный кабинет'
            subtitle='Подберите кредит под задачу бизнеса, подайте заявку и следите за решением — всё в одном месте.'
            roles={['CLIENT']}
            demoTitle='Выберите компанию для проверки'
            register={
              <Typography.Text view='primary-small' color='secondary' tag='p'>
                Нет учётной записи? <Link to='/register'>Зарегистрироваться в SigmaBank</Link><br />
                <Link to='/sales/login'>Вход для агента по продажам</Link><br />
                <Link to='/shop'>Магазин оборудования</Link>
              </Typography.Text>
            }
          />
        }
      />
      <Route path='/sales/login' element={<LoginScreen
        title='Вход для агента по продажам' product='Кабинет агента' roles={['SALES_AGENT']}
        subtitle='Следите за заказами, этапами заявок и начислением вознаграждения.'
        demoTitle='Демонстрационный вход' register={<Link to='/login'>Вход для клиента</Link>}
      />} />
      <Route path='/shop' element={<Suspense fallback={<Loading />}><ShopPage /></Suspense>} />
      <Route path='/shop/checkout' element={<Suspense fallback={<Loading />}><ShopCheckoutPage /></Suspense>} />
      <Route path='/orders/:token' element={<Suspense fallback={<Loading />}><OrderCheckoutPage /></Suspense>} />
      <Route path='/purchases/:id' element={user
        ? (user.role === 'CLIENT' ? <Shell /> : <Navigate to='/sales' replace />)
        : <LoginScreen product='Покупка в кредит' title='Вход для просмотра заказа'
          subtitle='Войдите в кабинет компании, которая оформляла покупку.' roles={['CLIENT']}
          demoTitle='Выберите компанию для проверки' />}>
        <Route index element={<Suspense fallback={<Loading />}><PurchasePage /></Suspense>} />
      </Route>
      <Route path='/sales' element={salesPage} />
      <Route path='/sales/:id' element={<Navigate to='/sales' replace />} />
      <Route path='/referral/:token' element={<Suspense fallback={<Loading />}><InvitationPage /></Suspense>} />
      <Route path='/register' element={user?.role === 'SALES_AGENT' ? <Navigate to='/sales' replace /> : <RegisterPage />} />
      <Route
        element={
          <RequireAuth>
            {user?.role === 'SALES_AGENT' ? <Navigate to='/sales' replace /> : <Shell />}
          </RequireAuth>
        }
      >
        <Route index element={<HomePage />} />
        <Route path='credit' element={<CreditPage />} />
        <Route path='applications' element={<ApplicationsPage />} />
        <Route path='applications/:id' element={<ApplicationPage />} />
        <Route path='company' element={<CompanyPage />} />
      </Route>
      <Route path='*' element={<Navigate to='/' replace />} />
    </Routes>
    </>
  );
}
