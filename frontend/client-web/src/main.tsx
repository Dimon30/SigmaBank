import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter, HashRouter } from 'react-router';
import { AuthProvider } from '@smartcredit/shared';
import '@smartcredit/shared/styles.css';
import './client.css';
import { App } from './App';
import { ThemeProvider } from './components/Theme';
import './design.css';
import './refinements.css';
import './patterns.css';

const Router = import.meta.env.VITE_PAGES === 'true' ? HashRouter : BrowserRouter;

const queryClient = new QueryClient({
  defaultOptions: { queries: { retry: 1, refetchOnWindowFocus: false, staleTime: 5_000 } },
});

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <Router>
        <AuthProvider
          storageKey='sc-client-session'
          roles={['CLIENT']}
          wrongAppMessage='Это кабинет клиента. Сотрудники банка входят в рабочее место — http://localhost:3001'
        >
          <ThemeProvider><App /></ThemeProvider>
        </AuthProvider>
      </Router>
    </QueryClientProvider>
  </StrictMode>,
);
