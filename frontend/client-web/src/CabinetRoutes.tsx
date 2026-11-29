import { Typography } from '@alfalab/core-components-typography';
import { Link, Navigate, Outlet, Route, Routes, useLocation } from 'react-router';
import { lazy, Suspense, useLayoutEffect, useRef } from 'react';
import { CabinetHeader } from './components/CabinetHeader';
import { Loading, LoginScreen, Page, RequireAuth, ThemeButton, useAuth, useEventStream } from '@smartcredit/shared';
import { ApplicationPage } from './pages/ApplicationPage';
import { ApplicationsPage } from './pages/ApplicationsPage';
import { CompanyPage } from './pages/CompanyPage';
import { CreditPage } from './pages/CreditPage';
import { HomePage } from './pages/HomePage';
import { RegisterPage } from './pages/RegisterPage';
import { ProfilePage } from './pages/ProfilePage';
import { RegistrationPendingPage } from './pages/RegistrationPendingPage';

const PurchaseOptionsPage = lazy(() => import('./purchaseOptions/PurchaseOptionsPage').then(m => ({ default: m.PurchaseOptionsPage })));
const SalesWorkspace = lazy(() => import('./referrals/SalesWorkspace').then((module) => ({ default: module.SalesWorkspace })));

const InvitationPage = lazy(() => import('./referrals/InvitationPage').then((module) => ({ default: module.InvitationPage })));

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

export default function CabinetRoutes() {
  const { user } = useAuth();
  const salesLogin = <LoginScreen
    title='Вход для агента по продажам' product='Кабинет агента' roles={['SALES_AGENT']}
    subtitle='Готовьте кредитные черновики на встречах с клиентами и следите за оформлением.'
    demoTitle='Демонстрационный вход'
  />;
  const salesPage = user?.role === 'SALES_AGENT'
    ? <Suspense fallback={<Loading fullscreen />}><SalesWorkspace /></Suspense>
    : user ? <Navigate to='/' replace /> : salesLogin;
  return (
    <>
      <div className='sigma-public-theme'><ThemeButton /></div>
      <Routes>
        <Route path='/registration/pending' element={<RegistrationPendingPage />} />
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
                  Нет учётной записи? <Link to='/register'>Зарегистрироваться в SigmaBank</Link>
                </Typography.Text>
              }
            />
          }
        />
        <Route path='/sales/login' element={user?.role === 'SALES_AGENT' ? <Navigate to='/sales?section=meeting' replace /> : salesLogin} />
        <Route path='/orders/:token' element={<Suspense fallback={<Loading fullscreen />}><OrderCheckoutPage /></Suspense>} />
        <Route path='/purchases/:id' element={user
          ? (user.role === 'CLIENT' ? <Shell /> : <Navigate to='/sales' replace />)
          : <LoginScreen product='Покупка в кредит' title='Вход для просмотра заказа'
            subtitle='Войдите в кабинет компании, которая оформляла покупку.' roles={['CLIENT']}
            demoTitle='Выберите компанию для проверки' />}>
          <Route index element={<Suspense fallback={<Page title='Заказ'><Loading /></Page>}><PurchasePage /></Suspense>} />
        </Route>
        <Route path='/sales' element={salesPage} />
        <Route path='/sales/:id' element={<Navigate to='/sales' replace />} />
        <Route path='/referral/:token' element={<Suspense fallback={<Loading fullscreen />}><InvitationPage /></Suspense>} />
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
          <Route path='purchases/:id/options' element={<Suspense fallback={<Loading />}><PurchaseOptionsPage /></Suspense>} />
          <Route path='company' element={<CompanyPage />} />
          <Route path='profile' element={<ProfilePage />} />
        </Route>
        <Route path='*' element={<Navigate to='/' replace />} />
      </Routes>
    </>
  );
}
