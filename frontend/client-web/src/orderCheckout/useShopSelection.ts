import { requestId } from '@smartcredit/shared';
import { useRef, useState } from 'react';

type Attempt = { cart: string; id: string };
type Draft = { quantities: Record<string, number>; attempt: Attempt | null };
const emptyDraft = (): Draft => ({ quantities: {}, attempt: null });

function savedAttempt(key: string): Attempt | null {
  try { return JSON.parse(sessionStorage.getItem(key) ?? 'null'); }
  catch { return null; }
}

function storeAttempt(key: string, attempt: Attempt | null) {
  try {
    if (attempt) sessionStorage.setItem(key, JSON.stringify(attempt));
    else sessionStorage.removeItem(key);
  } catch { /* Повтор доступен в открытой форме. */ }
}

// Храним черновик рядом с данными роутера в той же записи истории.
function storeShopDraft(draft: Draft | null): boolean {
  try {
    const state = { ...window.history.state };
    if (draft) state.sigmaShopDraft = draft;
    else delete state.sigmaShopDraft;
    window.history.replaceState(state, '');
    return true;
  } catch { return false; }
}

export function useShopSelection(shop: boolean, requestStorageKey: string) {
  const [initial] = useState<Draft>(() => (shop && window.history.state?.sigmaShopDraft) || emptyDraft());
  const latest = useRef(initial);
  const [quantities, setQuantities] = useState(initial.quantities);

  const setQuantity = (sku: string, quantity: number) => {
    const next = { ...latest.current.quantities, [sku]: quantity };
    latest.current = { ...latest.current, quantities: next };
    if (shop) storeShopDraft(latest.current);
    setQuantities(next);
  };

  const requestFor = (cart: string) => {
    const saved = latest.current.attempt ? null : savedAttempt(requestStorageKey);
    const previous = latest.current.attempt ?? saved;
    const attempt = previous?.cart === cart && previous.id ? previous : { cart, id: requestId() };
    latest.current = { ...latest.current, attempt };
    if (!shop || !storeShopDraft(latest.current)) storeAttempt(requestStorageKey, attempt);
    else if (saved?.id === attempt.id) storeAttempt(requestStorageKey, null);
    return attempt.id;
  };

  const complete = (id: string) => {
    if (shop && window.history.state?.sigmaShopDraft?.attempt?.id === id) storeShopDraft(null);
    if (savedAttempt(requestStorageKey)?.id === id) storeAttempt(requestStorageKey, null);
    latest.current = emptyDraft();
    setQuantities(latest.current.quantities);
  };

  return { quantities, setQuantity, requestFor, complete };
}
