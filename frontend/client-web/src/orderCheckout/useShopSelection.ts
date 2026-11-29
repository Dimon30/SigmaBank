import { requestId, useAuth, formDraftKey, readFormDraft, writeFormDraft, removeFormDraft } from '@smartcredit/shared';
import { useRef, useState } from 'react';
import { useLocation } from 'react-router';

type Attempt = { cart: string; id: string };
type Draft = { quantities: Record<string, number>; attempt: Attempt | null };
const emptyDraft = (): Draft => ({ quantities: {}, attempt: null });

function attemptOf(value: unknown): Attempt | null {
  if (!value || typeof value !== 'object' || !('cart' in value) || !('id' in value)) return null;
  return typeof value.cart === 'string' && typeof value.id === 'string' && value.id.length > 0
    ? { cart: value.cart, id: value.id } : null;
}

function savedAttempt(key: string): Attempt | null {
  try { return attemptOf(JSON.parse(sessionStorage.getItem(key) ?? 'null')); }
  catch { return null; }
}

function storeAttempt(key: string, attempt: Attempt | null) {
  try {
    if (attempt) sessionStorage.setItem(key, JSON.stringify(attempt));
    else sessionStorage.removeItem(key);
  } catch { /* Повтор доступен в открытой форме. */ }
}

export function useShopSelection(requestStorageKey: string, defaults: Record<string, number>) {
  const { draftScope } = useAuth();
  const location = useLocation();
  const entryKey = formDraftKey(draftScope, 'order-cart-entry:SHOP:' + location.key);
  const [initial] = useState<Draft>(() => {
    const saved = readFormDraft(entryKey);
    if (!saved || typeof saved !== 'object' || !('quantities' in saved)
        || !saved.quantities || typeof saved.quantities !== 'object' || Array.isArray(saved.quantities)) {
      return { quantities: defaults, attempt: null };
    }
    const quantities = Object.fromEntries(Object.entries(saved.quantities).filter(([sku, quantity]) =>
      Object.hasOwn(defaults, sku) && typeof quantity === 'number' && Number.isInteger(quantity)
        && quantity >= (sku === 'CNC_BASE' ? 1 : 0) && quantity <= 5));
    return { quantities: { ...defaults, ...quantities }, attempt: 'attempt' in saved ? attemptOf(saved.attempt) : null };
  });
  const latest = useRef(initial);
  const [quantities, setQuantities] = useState(initial.quantities);

  const setQuantity = (sku: string, quantity: number) => {
    const next = { ...latest.current.quantities, [sku]: quantity };
    latest.current = { ...latest.current, quantities: next };
    writeFormDraft(entryKey, latest.current);
    setQuantities(next);
  };

  const requestFor = (cart: string) => {
    const saved = latest.current.attempt ? null : savedAttempt(requestStorageKey);
    const previous = latest.current.attempt ?? saved;
    const attempt = previous?.cart === cart && previous.id ? previous : { cart, id: requestId() };
    latest.current = { ...latest.current, attempt };
    if (!writeFormDraft(entryKey, latest.current)) storeAttempt(requestStorageKey, attempt);
    else if (saved?.id === attempt.id) storeAttempt(requestStorageKey, null);
    return attempt.id;
  };

  const complete = (id: string) => {
    if (latest.current.attempt?.id === id) {
      removeFormDraft(entryKey);
    }
    if (savedAttempt(requestStorageKey)?.id === id) storeAttempt(requestStorageKey, null);
    latest.current = emptyDraft();
    setQuantities(latest.current.quantities);
  };

  return { quantities, setQuantity, requestFor, complete };
}
