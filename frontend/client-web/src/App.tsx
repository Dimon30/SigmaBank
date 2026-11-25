import { Typography } from '@alfalab/core-components-typography';
import { Link, Navigate, Outlet, Route, Routes, useLocation } from 'react-router';
import { useEffect, useLayoutEffect, useRef } from 'react';
import { CabinetHeader } from './components/CabinetHeader';
import { LoginScreen, RequireAuth, ThemeButton, useAuth, useEventStream } from '@smartcredit/shared';
import { ApplicationPage } from './pages/ApplicationPage';
import { ApplicationsPage } from './pages/ApplicationsPage';
import { CompanyPage } from './pages/CompanyPage';
import { CreditPage } from './pages/CreditPage';
import { HomePage } from './pages/HomePage';
import { RegisterPage } from './pages/RegisterPage';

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
  '/login': 'Вход в кабинет', '/register': 'Подключение компании', '/credit': 'Подобрать кредит',
  '/company': 'Компания', '/applications': 'Мои заявки',
};

function pageTitle(pathname: string): string {
  if (pathname.startsWith('/applications/')) return 'Заявка';
  return PAGE_TITLES[pathname] ?? 'Кредитный кабинет';
}

export function App() {
  const { pathname } = useLocation();
  useEffect(() => {
    const title = pageTitle(pathname);
    document.title = title + ' — SigmaBank';
  }, [pathname]);
  return (
    <>
    <div className='sigma-public-theme'><ThemeButton /></div>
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
                Нет учётной записи? <Link to='/register'>Подключить компанию</Link>
              </Typography.Text>
            }
          />
        }
      />
      <Route path='/register' element={<RegisterPage />} />
      <Route
        element={
          <RequireAuth>
            <Shell />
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
