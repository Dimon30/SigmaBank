import { Navigate, Outlet, Route, Routes } from 'react-router';
import { AppHeader, LoginScreen, RequireAuth, useAuth, useEventStream } from '@smartcredit/shared';
import { DashboardPage } from './pages/DashboardPage';
import { DossierPage } from './pages/DossierPage';
import { QueuePage } from './pages/QueuePage';

const NAV = [
  { to: '/', title: 'Очередь заявок' },
  { to: '/dashboard', title: 'Дашборд' },
];

function Shell() {
  const { token } = useAuth();
  const live = useEventStream(token);
  return (
    <>
      <AppHeader product='Рабочее место кредитного аналитика' nav={NAV} live={live} />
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
            product='Рабочее место'
            title='Вход для сотрудников банка'
            subtitle='Очередь заявок, досье клиента, решения по нестандартным случаям.'
            roles={['UNDERWRITER', 'HEAD']}
            demoTitle='Демо-сотрудники'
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
        <Route path='applications/:id' element={<DossierPage />} />
        <Route path='dashboard' element={<DashboardPage />} />
      </Route>
      <Route path='*' element={<Navigate to='/' replace />} />
    </Routes>
  );
}
