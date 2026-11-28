import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { Navigate } from 'react-router';
import { createApiClient, unwrap, type ApiClient } from '../api/client';
import { ApiError } from '../api/http';
import type { Role, TokenResponse, UserView } from '../api/types';

interface AuthApi {
  api: ApiClient;
  user: UserView | null;
  token: string | null;
  login: (login: string, password: string) => Promise<void>;
  demoLogin: (login: string) => Promise<void>;
  /** Начать сессию по токену, полученному не через вход (например, после регистрации). */
  startSession: (response: TokenResponse) => void;
  logout: () => void;
}

const AuthContext = createContext<AuthApi | null>(null);

function readSession<T>(key: string): T | null {
  try {
    const raw = sessionStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T) : null;
  } catch {
    return null;
  }
}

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
  const [session, setSession] = useState<TokenResponse | null>(() => {
    const saved = readSession<TokenResponse>(storageKey);
    return saved?.user && roles.includes(saved.user.role) && new Date(saved.expiresAt) > new Date() ? saved : null;
  });
  const tokenRef = useRef<string | null>(session?.accessToken ?? null);

  const logout = useCallback(() => {
    tokenRef.current = null;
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
      if (!roles.includes(response.user.role)) {
        throw new ApiError(403, 'WRONG_APP', wrongAppMessage);
      }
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
    api
      .GET('/api/v1/auth/me')
      .then(({ data, response }) => {
        if (!active || token !== tokenRef.current) return;
        if (response.status === 401 || response.status === 403) { logout(); return; }
        if (!response.ok || !data) return;
        if (!roles.includes(data.role)) { logout(); return; }
        setSession((s) => (s ? { ...s, user: data } : s));
      })
      .catch(() => undefined);
    return () => { active = false; };
  }, [api, logout, roles, token]);

  const value = useMemo(
    () => ({ api, user: session?.user ?? null, token: session?.accessToken ?? null, login, demoLogin, startSession: accept, logout }),
    [api, session, login, demoLogin, accept, logout],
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
