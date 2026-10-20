import { Typography } from '@alfalab/core-components-typography';
import { Link, Navigate, Outlet, Route, Routes } from 'react-router';
import { AppHeader, LoginScreen, RequireAuth, useAuth, useEventStream } from '@smartcredit/shared';
import { ApplicationPage } from './pages/ApplicationPage';
import { ApplicationsPage } from './pages/ApplicationsPage';
import { CompanyPage } from './pages/CompanyPage';
import { CreditPage } from './pages/CreditPage';
import { HomePage } from './pages/HomePage';
import { RegisterPage } from './pages/RegisterPage';

const NAV = [
  { to: '/', title: 'Главная' },
  { to: '/credit', title: 'Получить кредит' },
  { to: '/applications', title: 'Мои заявки' },
  { to: '/company', title: 'Компания' },
];

function Shell() {
  const { token } = useAuth();
  const live = useEventStream(token);
  return (
    <>
      <AppHeader product='Кредитный кабинет' nav={NAV} live={live} />
      <Outlet />
    </>
  );
}

export function App() {
  return (
    <Routes>
      <Route
        path='/login'
        element={
          <LoginScreen
            product='Кредитный кабинет'
            title='Вход в кредитный кабинет'
            subtitle='Подберите кредит под задачу бизнеса, подайте заявку и следите за решением — всё в одном месте.'
            roles={['CLIENT']}
            demoTitle='Демо-клиенты: по одному на каждый сценарий'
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
  );
}
