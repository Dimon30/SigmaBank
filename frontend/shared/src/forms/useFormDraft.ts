import { useRef, useState, type SetStateAction } from 'react';
import { useAuth } from '../auth/AuthProvider';
import { formDraftKey, formFields, readFormDraft, removeFormDraft, writeFormDraft } from './draftStorage';

/** Save edits synchronously, before a Back navigation or reload can unmount the form.
 * Only edited fields override fresh server defaults; no effect writes on unmount.
 */
export function useFormDraft<T extends object>(name: string, defaults: T, nullableTypes: Partial<Record<keyof T, 'string' | 'number'>> = {}) {
  const { draftScope } = useAuth();
  const key = formDraftKey(draftScope, name);
  const [stored, setStored] = useState(() => ({ key, patch: formFields(defaults, readFormDraft(key), nullableTypes) }));
  const current = stored.key === key ? stored : { key, patch: formFields(defaults, readFormDraft(key), nullableTypes) };
  const ref = useRef(current);
  ref.current = current;
  const values = { ...defaults, ...current.patch };
  const defaultsRef = useRef(defaults);
  defaultsRef.current = defaults;

  const setValues = (action: SetStateAction<T>) => {
    const previous = { ...defaultsRef.current, ...ref.current.patch };
    const next = typeof action === 'function' ? (action as (value: T) => T)(previous) : action;
    const changes = Object.fromEntries(Object.entries(next).filter(([field, value]) =>
      value !== previous[field as keyof T]));
    const patch = { ...ref.current.patch, ...formFields(defaultsRef.current, changes, nullableTypes) };
    ref.current = { key, patch };
    writeFormDraft(key, patch);
    setStored(ref.current);
  };
  const setField = <K extends keyof T>(field: K, value: T[K]) => setValues(previous => ({ ...previous, [field]: value }));
  const clear = () => {
    removeFormDraft(key);
    ref.current = { key, patch: {} };
    setStored(ref.current);
  };
  return { values, setValues, setField, clear, dirty: Object.keys(current.patch).length > 0 };
}
