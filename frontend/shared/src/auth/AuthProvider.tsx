import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { Navigate } from 'react-router';
import { useQueryClient } from '@tanstack/react-query';
import { createApiClient, unwrap, type ApiClient } from '../api/client';
import { ApiError } from '../api/http';
import type { Role, TokenResponse, UserView } from '../api/types';
import { isSession, isUser, readSession } from './session';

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
  const queryClient = useQueryClient();
  const sessionGeneration = useRef(0);
  const [session, setSession] = useState<TokenResponse | null>(() => {
    const saved = readSession(storageKey, roles);
    return saved && isSession(saved) ? saved : null;
  });
  const tokenRef = useRef<string | null>(session?.accessToken ?? null);

  const logout = useCallback(() => {
    sessionGeneration.current += 1;
    tokenRef.current = null;
    writeSession(storageKey, null);
    setSession(null);
    queryClient.clear();
  }, [queryClient, storageKey]);

  const api = useMemo(() => createApiClient(() => tokenRef.current, logout), [logout]);

  const accept = useCallback(
    (response: TokenResponse) => {
      if (!isSession(response)) {
        throw new ApiError(502, 'INVALID_SESSION', 'Сервер вернул некорректную или истёкшую сессию');
      }
      if (!roles.includes(response.user.role)) {
        throw new ApiError(403, 'WRONG_APP', wrongAppMessage);
      }
      sessionGeneration.current += 1;
      tokenRef.current = response.accessToken;
      writeSession(storageKey, response);
      queryClient.clear();
      setSession(response);
    },
    [queryClient, roles, storageKey, wrongAppMessage],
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
    const checkedToken = tokenRef.current;
    if (!checkedToken) return;
    const generation = sessionGeneration.current;
    const isCurrentSession = () => sessionGeneration.current === generation && tokenRef.current === checkedToken;
    api
      .GET('/api/v1/auth/me')
      .then(({ data, response }) => {
        if (!isCurrentSession()) return;
        if (!response.ok || !data || !isUser(data) || !roles.includes(data.role)) logout();
        else setSession((s) => (s && s.accessToken === checkedToken ? { ...s, user: data } : s));
      })
      .catch((error: unknown) => {
        // A network failure should not destroy a valid persisted session. A stale 401 is ignored.
        if (isCurrentSession() && error instanceof ApiError && error.status === 401) logout();
      });
  }, [api, logout, roles]);

  const value = useMemo(
    () => ({ api, user: session?.user ?? null, token: session?.accessToken ?? null, login, demoLogin, startSession: accept, logout }),
    [api, session, login, demoLogin, accept, logout],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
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
