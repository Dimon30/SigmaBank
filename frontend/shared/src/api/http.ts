import { apiPayload } from './viewModels';

/** Ошибка API в едином формате сервера: { code, message, details } */
export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message: string,
    public readonly details?: unknown,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

type TokenProvider = () => string | null;
let tokenProvider: TokenProvider = () => null;

/** Каждое приложение (кабинет клиента, рабочее место) хранит свой токен и передаёт его сюда. */
export function setTokenProvider(provider: TokenProvider): void {
  tokenProvider = provider;
}

export const API_ORIGIN = (import.meta.env.VITE_API_ORIGIN || '').replace(/\/+$/, '');
export const API_BASE = `${API_ORIGIN}/api/v1`;
export const API_AVAILABLE = import.meta.env.VITE_PAGES !== 'true' || Boolean(API_ORIGIN);

export async function apiFetch<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers);
  headers.set('Accept', 'application/json');
  if (init.body && !(init.body instanceof FormData)) {
    headers.set('Content-Type', 'application/json');
  }
  const token = tokenProvider();
  if (token) headers.set('Authorization', `Bearer ${token}`);

  const response = await fetch(`${API_BASE}${path}`, { ...init, headers });
  if (!response.ok) throw await errorOf(response);
  if (response.status === 204) return undefined as T;
  return apiPayload((await response.json()) as T) as T;
}

/** Ошибка из ответа сервера; 413 от прокси приходит без JSON — сообщение подставляем сами. */
async function errorOf(response: Response, fallback?: string): Promise<ApiError> {
  let body: { code?: string; message?: string } | null = null;
  try {
    body = await response.json();
  } catch {
    body = null;
  }
  if (response.status === 413 && !body) return new ApiError(413, 'FILE_TOO_LARGE', 'Файл больше 10 МБ');
  return new ApiError(response.status, body?.code ?? `HTTP_${response.status}`, body?.message ?? fallback ?? response.statusText, body);
}

const authHeaders = (token: string | null): HeadersInit => (token ? { Authorization: `Bearer ${token}` } : {});

/** Загрузка файла (multipart/form-data): заголовок с границей частей браузер ставит сам. */
export async function uploadFile<T>(path: string, file: File, token: string | null): Promise<T> {
  const body = new FormData();
  body.append('file', file);
  const response = await fetch(`${API_BASE}${path}`, { method: 'POST', headers: authHeaders(token), body });
  if (!response.ok) throw await errorOf(response, response.status >= 500
    ? 'Сервис загрузки временно недоступен — попробуйте ещё раз'
    : 'Не удалось загрузить файл — проверьте формат и попробуйте ещё раз');
  return apiPayload((await response.json()) as T) as T;
}

/** Скачивание с авторизацией: обычная ссылка не передаст Bearer-токен, поэтому файл берём через blob. */
export async function downloadFile(path: string, token: string | null, fallbackName: string): Promise<void> {
  const response = await fetch(`${API_BASE}${path}`, { headers: authHeaders(token) });
  if (!response.ok) throw await errorOf(response);
  const blob = await response.blob();
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = fileNameOf(response.headers.get('Content-Disposition')) ?? fallbackName;
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

/** Имя файла из Content-Disposition: filename*=UTF-8''… (кириллица) или filename="…". */
function fileNameOf(header: string | null): string | null {
  if (!header) return null;
  const encoded = /filename\*=UTF-8''([^;]+)/i.exec(header)?.[1];
  if (encoded) return decodeURIComponent(encoded);
  return /filename="([^"]+)"/i.exec(header)?.[1] ?? null;
}
