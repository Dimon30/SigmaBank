import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router';
import { AuthProvider, ThemeProvider } from '@smartcredit/shared';
import '@smartcredit/shared/styles.css';
import '@smartcredit/shared/design.css';
import './bank.css';
import { App } from './App';
import { startTelemetry } from '@smartcredit/shared';

startTelemetry('bank-web');

const queryClient = new QueryClient({
  defaultOptions: { queries: { retry: 1, refetchOnWindowFocus: false, staleTime: 5_000 } },
});

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <BrowserRouter>
        <AuthProvider
          storageKey='sc-bank-session'
          roles={['UNDERWRITER', 'HEAD']}
          wrongAppMessage='Это рабочее место сотрудника банка. Клиенты входят в кредитный кабинет — http://localhost:3000'
        >
          <ThemeProvider><App /></ThemeProvider>
        </AuthProvider>
      </BrowserRouter>
    </QueryClientProvider>
  </StrictMode>,
);
