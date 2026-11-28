import type { Role, TokenResponse, UserView } from '../api/types';
import { isRecord, isNullableString } from '../api/validation.ts';

const roles = { CLIENT: true, SALES_AGENT: true, UNDERWRITER: true, HEAD: true } satisfies Record<Role, true>;
export const isRole = (value: unknown): value is Role => typeof value === 'string' && Object.hasOwn(roles, value);

export function isUser(value: unknown): value is UserView {
  if (!isRecord(value)) return false;
  return ['id', 'login', 'fullName'].every(key => typeof value[key] === 'string' && value[key].trim().length > 0)
    && isRole(value['role']) && ['position', 'companyId', 'companyName'].every(key => isNullableString(value[key]))
    && ['phone', 'email'].every(key => value[key] === undefined || isNullableString(value[key]));
}

export function isSession(value: unknown, now = Date.now()): value is TokenResponse {
  return isRecord(value) && typeof value['accessToken'] === 'string' && value['accessToken'].trim().length > 0
    && typeof value['expiresAt'] === 'string' && Date.parse(value['expiresAt']) > now && isUser(value['user']);
}

export function readSession(key: string, allowedRoles: readonly Role[]): TokenResponse | null {
  let raw: string | null;
  try {
    raw = sessionStorage.getItem(key);
  } catch { return null; }
  if (raw === null) return null;
  let value: unknown;
  try { value = JSON.parse(raw); } catch {
    try { sessionStorage.removeItem(key); } catch { /* Storage may be unavailable. */ }
    return null;
  }
  if (isSession(value) && allowedRoles.includes(value.user.role)) return value;
  try { sessionStorage.removeItem(key); } catch { /* Storage may be unavailable. */ }
  return null;
}
