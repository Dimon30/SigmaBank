const PREFIX = 'sc-form-draft:v1:';
export const FORM_DRAFT_TTL = 24 * 60 * 60 * 1000;

export function formDraftKey(scope: string, name: string): string {
  return `${PREFIX}${encodeURIComponent(scope)}:${encodeURIComponent(name)}`;
}

export function removeFormDraft(key: string) {
  try { sessionStorage.removeItem(key); } catch { /* Storage can be disabled. */ }
}

export function readFormDraft(key: string): unknown {
  try {
    const raw = sessionStorage.getItem(key);
    if (raw === null) return null;
    const saved: unknown = JSON.parse(raw);
    if (saved && typeof saved === 'object' && 'version' in saved && saved.version === 1
        && 'savedAt' in saved && typeof saved.savedAt === 'number'
        && Number.isFinite(saved.savedAt) && saved.savedAt <= Date.now()
        && Date.now() - saved.savedAt < FORM_DRAFT_TTL && 'data' in saved) return saved.data;
  } catch { /* Invalid or unavailable storage must not break a form. */ }
  removeFormDraft(key);
  return null;
}

export function writeFormDraft(key: string, data: unknown) {
  try { sessionStorage.setItem(key, JSON.stringify({ version: 1, savedAt: Date.now(), data })); return true; }
  catch { return false; }
}

function scopeKeys(scope: string): string[] {
  const prefix = `${PREFIX}${encodeURIComponent(scope)}:`;
  try { return Object.keys(sessionStorage).filter(key => key.startsWith(prefix)); }
  catch { return []; }
}

export function clearFormDrafts(scope: string) {
  scopeKeys(scope).forEach(removeFormDraft);
}

/** Only purchase inputs follow the guest into their authenticated checkout. */
export function adoptGuestOrderDrafts(guestScope: string, userScope: string) {
  for (const key of scopeKeys(guestScope)) {
    let name: string;
    try { name = decodeURIComponent(key.slice(key.lastIndexOf(':') + 1)); }
    catch { removeFormDraft(key); continue; }
    if (!name.startsWith('order-')) continue;
    const data = readFormDraft(key);
    const target = formDraftKey(userScope, name);
    if (data !== null && readFormDraft(target) === null) writeFormDraft(target, data);
  }
}

/** A form's defaults are its allowlist. Files, credentials and unexpected fields are excluded. */
export function formFields<T extends object>(defaults: T, value: unknown, nullableTypes: Partial<Record<keyof T, 'string' | 'number'>> = {}): Partial<T> {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return {};
  const result: Record<string, unknown> = {};
  for (const [key, fallback] of Object.entries(defaults)) {
    if (/password|accessToken|passport|cvv|^pin$|^otp$/i.test(key) || !Object.hasOwn(value, key)) continue;
    const field: unknown = (value as Record<string, unknown>)[key];
    const nullableType = nullableTypes[key as keyof T];
    if (nullableType) {
      if (field === null || (typeof field === nullableType
          && (typeof field !== 'number' || Number.isFinite(field))
          && (typeof field !== 'string' || field.length <= 10_000))) result[key] = field;
      continue;
    }
    if ((typeof fallback === 'string' && typeof field === 'string' && field.length <= 10_000)
        || (typeof fallback === 'number' && typeof field === 'number' && Number.isFinite(field))
        || (typeof fallback === 'boolean' && typeof field === 'boolean')) result[key] = field;
  }
  return result as Partial<T>;
}
