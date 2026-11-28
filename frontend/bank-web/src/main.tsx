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

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <BrowserRouter>
      <AuthProvider
        storageKey='sc-bank-session'
        roles={['UNDERWRITER', 'HEAD']}
        wrongAppMessage='Для входа требуется учётная запись сотрудника банка.'
      >
        <ThemeProvider><App /></ThemeProvider>
      </AuthProvider>
    </BrowserRouter>
  </StrictMode>,
);
