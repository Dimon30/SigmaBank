import { responseError, requestError, invalidResponse, ApiError } from './errors';
import { isDocumentView, isRecord } from './validation';
import type { DocumentView } from './types';
export { ApiError } from './errors';

export const API_ORIGIN = (import.meta.env['VITE_API_ORIGIN'] || '').replace(/\/+$/, '');
export const API_BASE = `${API_ORIGIN}/api/v1`;
export const API_AVAILABLE = import.meta.env['VITE_PAGES'] !== 'true' || Boolean(API_ORIGIN);

export async function apiFetch<T>(path: string, decode: (value: unknown) => T, init: RequestInit = {}, token: string | null = null): Promise<T> {
  const headers = new Headers(init.headers);
  headers.set('Accept', 'application/json');
  if (init.body && !(init.body instanceof FormData)) {
    headers.set('Content-Type', 'application/json');
  }
  if (token) headers.set('Authorization', `Bearer ${token}`);

  const response = await fetchResponse(`${API_BASE}${path}`, { ...init, headers });
  if (!response.ok) throw await errorOf(response);
  return decodeJson(response, decode);
}

function decodeJson<T>(response: Response, decode: (value: unknown) => T): Promise<T> {
  return response.json().then((value: unknown) => {
    try { return decode(value); } catch (error) {
      if (error instanceof ApiError) throw error;
      throw invalidResponse();
    }
  }).catch((error: unknown) => {
    if (error instanceof ApiError) throw error;
    throw invalidResponse();
  });
}

/** Ошибка из ответа сервера; 413 от прокси приходит без JSON — сообщение подставляем сами. */
async function errorOf(response: Response, fallback?: string) {
  const body: unknown = await response.json().catch(() => null);
  return responseError(response.status, body, fallback);
}

async function fetchResponse(input: RequestInfo | URL, init?: RequestInit): Promise<Response> {
  try { return await fetch(input, init); } catch (error) { throw requestError(error); }
}

const authHeaders = (token: string | null): HeadersInit => (token ? { Authorization: `Bearer ${token}` } : {});

/** Загрузка файла (multipart/form-data): заголовок с границей частей браузер ставит сам. */
export async function uploadFile<T>(path: string, file: File, token: string | null, decode: (value: unknown) => T): Promise<T> {
  const body = new FormData();
  body.append('file', file);
  const response = await fetchResponse(`${API_BASE}${path}`, { method: 'POST', headers: authHeaders(token), body });
  if (!response.ok) {
    const hint = response.status >= 500 ? 'Сервис загрузки временно недоступен — попробуйте ещё раз'
      : response.status === 415 ? 'Не удалось загрузить файл — проверьте формат и попробуйте ещё раз' : undefined;
    throw await errorOf(response, hint);
  }
  return decodeJson(response, decode);
}

export function documentView(value: unknown): DocumentView {
  if (!isDocumentView(value)) throw invalidResponse();
  return value;
}

export function signingStatus(value: unknown): { state: string } {
  if (!isRecord(value) || typeof value['state'] !== 'string' || !value['state'].trim()) throw invalidResponse();
  return { state: value['state'] };
}

/** Скачивание с авторизацией: обычная ссылка не передаст Bearer-токен, поэтому файл берём через blob. */
export async function downloadFile(path: string, token: string | null, fallbackName: string): Promise<void> {
  const response = await fetchResponse(`${API_BASE}${path}`, { headers: authHeaders(token) });
  if (!response.ok) throw await errorOf(response);
  const blob = await response.blob();
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = fileNameOf(response.headers.get('Content-Disposition')) ?? safeFileName(fallbackName);
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

export async function fetchBlob(path: string, token: string | null, serviceError?: string): Promise<Blob> {
  const response = await fetchResponse(`${API_BASE}${path}`, { headers: authHeaders(token) });
  if (!response.ok) throw await errorOf(response, response.status >= 500 ? serviceError : undefined);
  return response.blob();
}

/** Имя файла из Content-Disposition: filename*=UTF-8''… (кириллица) или filename="…". */
function fileNameOf(header: string | null): string | null {
  if (!header) return null;
  const encoded = /filename\*=UTF-8''([^;]+)/i.exec(header)?.[1];
  if (encoded) {
    try { return safeFileName(decodeURIComponent(encoded)); } catch { /* Use the plain filename when encoding is malformed. */ }
  }
  const plain = /filename="([^"]+)"/i.exec(header)?.[1];
  return plain ? safeFileName(plain) : null;
}

function safeFileName(value: string): string {
  return value.replace(/[\\/\u0000-\u001f\u007f]/g, '_').trim() || 'document';
}
