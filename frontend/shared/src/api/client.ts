import createClient, { type Middleware } from 'openapi-fetch';
import { ApiError, API_ORIGIN } from './http';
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
      if (response.status === 401 && !request.url.includes('/auth/')) onUnauthorized();
      return response;
    },
  };
  client.use(auth);
  return client;
}

type Result<T> = { data?: T; error?: unknown; response: Response };

/** Разворачивает ответ openapi-fetch: данные или ApiError с кодом и сообщением сервера. */
export async function unwrap<T>(call: Promise<Result<T>>): Promise<ApiPayload<T>> {
  const { data, error, response } = await call;
  if (!response.ok || error !== undefined) {
    const body = (error ?? {}) as { code?: string; message?: string; details?: unknown };
    throw new ApiError(response.status, body.code ?? `HTTP_${response.status}`, body.message ?? 'Ошибка запроса', body.details);
  }
  return apiPayload(data as T);
}
