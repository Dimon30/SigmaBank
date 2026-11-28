import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter, HashRouter } from 'react-router';
import { AuthProvider, ThemeProvider } from '@smartcredit/shared';
import '@smartcredit/shared/styles.css';
import './client.css';
import { App } from './App';
import { startTelemetry } from '@smartcredit/shared';

startTelemetry('client-web');
import '@smartcredit/shared/design.css';

const Router = import.meta.env['VITE_PAGES'] === 'true' ? HashRouter : BrowserRouter;

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <Router>
      <AuthProvider
        storageKey='sc-client-session'
        roles={['CLIENT', 'SALES_AGENT']}
        wrongAppMessage='Это кабинет клиента. Сотрудники банка входят в рабочее место — http://localhost:3001'
      >
        <ThemeProvider><App /></ThemeProvider>
      </AuthProvider>
    </Router>
  </StrictMode>,
);
