import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router';
import { AuthProvider } from '@smartcredit/shared';
import '@smartcredit/shared/styles.css';
import './bank.css';
import { App } from './App';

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
          <App />
        </AuthProvider>
      </BrowserRouter>
    </QueryClientProvider>
  </StrictMode>,
);
