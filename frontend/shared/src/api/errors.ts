import { isRecord } from './validation.ts';

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly details: unknown;
  constructor(status: number, code: string, message: string, details?: unknown) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

function defaultMessage(status: number): string {
  if (status === 401) return 'Сессия истекла — войдите ещё раз';
  if (status === 403) return 'Недостаточно прав для этого действия';
  if (status === 413) return 'Файл больше 10 МБ';
  if (status >= 500) return 'Сервис временно недоступен — попробуйте ещё раз';
  return 'Не удалось выполнить запрос — попробуйте ещё раз';
}

export function responseError(status: number, value: unknown, fallback?: string): ApiError {
  const body = isRecord(value) ? value : {};
  const code = typeof body['code'] === 'string' && body['code'].trim() ? body['code'] : `HTTP_${status}`;
  const message = typeof body['message'] === 'string' && body['message'].trim()
    ? body['message']
    : status === 413
      ? defaultMessage(status)
      : fallback ?? defaultMessage(status);
  return new ApiError(status, code, message, body['details']);
}

export function requestError(error: unknown): Error {
  if (error instanceof ApiError || (error instanceof Error && error.name === 'AbortError')) return error;
  return new ApiError(0, 'NETWORK_ERROR', 'Не удалось связаться с сервером — проверьте подключение и повторите запрос');
}

export function invalidResponse(): ApiError {
  return new ApiError(502, 'INVALID_RESPONSE', 'Сервер вернул неполные или некорректные данные — обновите страницу или попробуйте позже');
}
