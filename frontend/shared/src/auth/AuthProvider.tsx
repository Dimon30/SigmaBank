import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { Navigate } from 'react-router';
import { createApiClient, unwrap, type ApiClient } from '../api/client';
import { ApiError } from '../api/http';
import type { Role, TokenResponse, UserView } from '../api/types';
import { isSession, isUser, readSession } from './session';
import { adoptGuestOrderDrafts, clearFormDrafts } from '../forms/draftStorage';

interface AuthApi {
  api: ApiClient;
  user: UserView | null;
  token: string | null;
  draftScope: string;
  login: (login: string, password: string) => Promise<void>;
  demoLogin: (login: string) => Promise<void>;
  /** Начать сессию по токену, полученному не через вход (например, после регистрации). */
  startSession: (response: TokenResponse) => void;
  logout: () => void;
}

const AuthContext = createContext<AuthApi | null>(null);

function writeSession(key: string, value: unknown) {
  try {
    if (value == null) sessionStorage.removeItem(key);
    else sessionStorage.setItem(key, JSON.stringify(value));
  } catch {
    /* хранилище недоступно (приватный режим) — сессия живёт до перезагрузки */
  }
}

/**
 * Вход и токен приложения. У кабинета клиента и рабочего места разные ключи хранения,
 * поэтому в одном браузере можно одновременно быть клиентом и аналитиком.
 */
export function AuthProvider({
  storageKey,
  roles,
  wrongAppMessage,
  children,
}: {
  storageKey: string;
  roles: Role[];
  wrongAppMessage: string;
  children: ReactNode;
}) {
  const sessionGeneration = useRef(0);
  const [session, setSession] = useState<TokenResponse | null>(() => readSession(storageKey, roles));
  const tokenRef = useRef<string | null>(session?.accessToken ?? null);
  const userIdRef = useRef(session?.user.id ?? 'guest');

  const logout = useCallback(() => {
    sessionGeneration.current += 1;
    tokenRef.current = null;
    clearFormDrafts(`${storageKey}:${userIdRef.current}`);
    clearFormDrafts(`${storageKey}:guest`);
    userIdRef.current = 'guest';
    writeSession(storageKey, null);
    setSession(null);
  }, [storageKey]);

  const token = session?.accessToken ?? null;
  const cache = useMemo(() => new QueryClient({
    defaultOptions: { queries: { retry: 1, refetchOnWindowFocus: false, staleTime: 5_000 } },
  }), [token]);
  const api = useMemo(() => createApiClient(() => token === tokenRef.current ? token : null, () => {
    if (token === tokenRef.current) logout();
  }), [token, logout]);

  const accept = useCallback(
    (response: TokenResponse) => {
      if (!isSession(response)) {
        throw new ApiError(502, 'INVALID_SESSION', 'Сервер вернул некорректную или истёкшую сессию');
      }
      if (!roles.includes(response.user.role)) {
        throw new ApiError(403, 'WRONG_APP', wrongAppMessage);
      }
      sessionGeneration.current += 1;
      if (userIdRef.current !== response.user.id) {
        if (userIdRef.current === 'guest') adoptGuestOrderDrafts(`${storageKey}:guest`, `${storageKey}:${response.user.id}`);
        clearFormDrafts(`${storageKey}:${userIdRef.current}`);
      }
      userIdRef.current = response.user.id;
      tokenRef.current = response.accessToken;
      writeSession(storageKey, response);
      setSession(response);
    },
    [roles, storageKey, wrongAppMessage],
  );

  const login = useCallback(
    async (login: string, password: string) => {
      accept(await unwrap(api.POST('/api/v1/auth/login', { body: { login, password } })));
    },
    [api, accept],
  );

  const demoLogin = useCallback(
    async (login: string) => {
      accept(await unwrap(api.POST('/api/v1/auth/demo-login', { body: { login } })));
    },
    [api, accept],
  );

  // Сессия из хранилища могла устареть (например, после сброса демо-данных) — проверяем её на сервере
  useEffect(() => {
    if (!token) return;
    let active = true;
    const generation = sessionGeneration.current;
    const isCurrentSession = () => active && generation === sessionGeneration.current && tokenRef.current === token;
    api.GET('/api/v1/auth/me')
      .then(({ data, response }) => {
        if (!isCurrentSession()) return;
        if (response.status === 401 || response.status === 403) { logout(); return; }
        if (!response.ok) return;
        if (!isUser(data) || !roles.includes(data.role)) { logout(); return; }
        setSession((s) => s?.accessToken === token ? { ...s, user: data } : s);
      })
      .catch((error: unknown) => {
        if (isCurrentSession() && error instanceof ApiError && error.status === 401) logout();
      });
    return () => { active = false; };
  }, [api, logout, roles, token]);

  const value = useMemo(
    () => ({ api, user: session?.user ?? null, token: session?.accessToken ?? null, draftScope: `${storageKey}:${session?.user.id ?? 'guest'}`, login, demoLogin, startSession: accept, logout }),
    [api, session, storageKey, login, demoLogin, accept, logout],
  );
  return (
    <QueryClientProvider key={token} client={cache}>
      <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
    </QueryClientProvider>
  );
}

export function useAuth(): AuthApi {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth вне AuthProvider');
  return ctx;
}

export function RequireAuth({ children }: { children: ReactNode }) {
  const { user } = useAuth();
  return user ? <>{children}</> : <Navigate to='/login' replace />;
}
