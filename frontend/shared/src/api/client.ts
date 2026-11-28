import createClient, { type Middleware } from 'openapi-fetch';
import { API_ORIGIN } from './http';
import { ApiError, responseError, requestError, invalidResponse } from './errors';
import type { paths } from './schema';
import { apiPayload, type ApiPayload } from './viewModels';

export type ApiClient = ReturnType<typeof createClient<paths>>;

/** Типизированный клиент API по OpenAPI-контракту сервера; токен и реакция на 401 — от приложения. */
export function createApiClient(getToken: () => string | null, onUnauthorized: () => void): ApiClient {
  const client = createClient<paths>({ baseUrl: API_ORIGIN });
  const auth: Middleware = {
    onRequest({ request }) {
      const token = getToken();
      if (token) request.headers.set('Authorization', `Bearer ${token}`);
      return request;
    },
    onResponse({ response, request }) {
      const authAction = /\/auth\/(login|demo-login|register)$/.test(new URL(request.url).pathname);
      const current = getToken();
      const sent = request.headers.get('Authorization');
      if (!authAction && sent !== (current ? `Bearer ${current}` : null)) {
        throw new ApiError(0, 'SESSION_CHANGED', 'Сессия изменилась — обновите данные');
      }
      if (response.status === 401 && !authAction) onUnauthorized();
      return response;
    },
  };
  client.use(auth);
  return client;
}

type Result<T> = { data?: T | undefined; error?: unknown; response: Response };

/** Разворачивает ответ openapi-fetch: данные или ApiError с кодом и сообщением сервера. */
export async function unwrap<T>(call: Promise<Result<T>>): Promise<ApiPayload<T>> {
  const { data, error, response } = await call.catch((error: unknown) => { throw requestError(error); });
  if (!response.ok || error !== undefined) {
    throw responseError(response.status, error);
  }
  if (data === undefined && response.status !== 204) throw invalidResponse();
  return apiPayload(data as T);
}
