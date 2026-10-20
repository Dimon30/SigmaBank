import { Typography } from '@alfalab/core-components-typography';
import { Navigate, Outlet, Route, Routes } from 'react-router';
import { AppHeader, Card, LoginScreen, Page, RequireAuth, SystemStatus, useAuth, useEventStream } from '@smartcredit/shared';

const NAV = [{ to: '/', title: 'Очередь заявок' }];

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

function QueuePage() {
  const { user } = useAuth();
  return (
    <Page title='Очередь заявок' subtitle={user ? `${user.fullName} · ${user.position ?? ''}` : undefined}>
      <Card title='Скоро здесь'>
        <Typography.Text view='primary-medium' tag='p'>
          Очередь заявок с фильтрами, досье клиента с результатами проверок и разбором скоринга, решения и запросы
          информации.
        </Typography.Text>
        <SystemStatus />
      </Card>
    </Page>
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
      </Route>
      <Route path='*' element={<Navigate to='/' replace />} />
    </Routes>
  );
}
