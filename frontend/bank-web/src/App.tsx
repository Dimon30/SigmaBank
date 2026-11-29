import { useEffect, useLayoutEffect } from 'react';
import { Link, Navigate, Outlet, Route, Routes, useLocation } from 'react-router';
import { AppHeader, LoginScreen, RequireAuth, ThemeButton, useAuth, useEventStream } from '@smartcredit/shared';
import { AuthorityPage } from './authority/AuthorityPage';
import { DashboardPage } from './pages/DashboardPage';
import { DossierPage } from './pages/DossierPage';
import { QueuePage } from './pages/QueuePage';
import { RegistrationReviewPage } from './pages/RegistrationReviewPage';

const NAV = [
  { to: '/', title: 'Очередь заявок' },
  { to: '/registration-requests', title: 'Проверка регистрации' },
];

const PAGE_TITLES: Record<string, string> = {
  '/login': 'Вход для сотрудников',
  '/dashboard': 'Дашборд',
  '/company-authorities': 'Полномочия представителей',
  '/registration-requests': 'Проверка регистрации',
};

function Shell() {
  const { token, user } = useAuth();
  const nav = user?.role === 'HEAD' ? [...NAV, { to: '/company-authorities', title: 'Полномочия' }, { to: '/dashboard', title: 'Дашборд' }] : NAV;
  const live = useEventStream(token);
  const { pathname } = useLocation();
  useLayoutEffect(() => {
    window.scrollTo({ top: 0, behavior: 'instant' });
    const heading = document.querySelector<HTMLElement>('main h1');
    if (heading) { heading.tabIndex = -1; heading.focus({ preventScroll: true }); }
  }, [pathname]);
  return (
    <>
      <AppHeader product='РАБОЧЕЕ МЕСТО' nav={nav} live={live} />
      <div className='sigma-route' key={pathname}><Outlet /></div>
      <footer className='sigma-footer'><Link to='/'>SigmaBank © 2026</Link><span>Рабочее место кредитного аналитика</span>{user?.role === 'HEAD' && <Link to='/dashboard'>Дашборд ↗</Link>}</footer>
    </>
  );
}

export function App() {
  const { user } = useAuth();
  const { pathname } = useLocation();
  useEffect(() => {
    const title = pathname.startsWith('/applications/')
      ? 'Досье заявки'
      : PAGE_TITLES[pathname] ?? 'Очередь заявок';
    document.title = `${title} — SigmaBank`;
  }, [pathname]);
  return (
    <>
      <div className='sigma-public-theme'><ThemeButton /></div>
      <Routes>
        <Route
          path='/login'
          element={
            <LoginScreen
              product='Рабочее место'
              title='Вход для сотрудников банка'
              subtitle='Очередь заявок, досье клиента, решения по нестандартным случаям.'
              roles={['UNDERWRITER', 'HEAD']}
              demoTitle='Быстрый вход для сотрудников банка'
            />
          }
        />
        <Route
          element={
            <RequireAuth>
              <Shell />
            </RequireAuth>
          }
        >
          <Route index element={<QueuePage />} />
          <Route path='registration-requests' element={<RegistrationReviewPage />} />
          <Route path='applications/:id' element={<DossierPage />} />
          <Route path='company-authorities' element={user?.role === 'HEAD' ? <AuthorityPage /> : <Navigate to='/' replace />} />
          <Route path='dashboard' element={user?.role === 'HEAD' ? <DashboardPage /> : <Navigate to='/' replace />} />
        </Route>
        <Route path='*' element={<Navigate to='/' replace />} />
      </Routes>
    </>
  );
}
