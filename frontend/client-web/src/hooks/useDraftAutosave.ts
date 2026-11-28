import { useEffect, useRef, useState } from 'react';
import { ApiError, unwrap, useAuth, type ApplicationForm, type ApplicationView, type JsonNode, type PurposeCode } from '@smartcredit/shared';
import { useSaveDraft, type DraftPatch } from '../api';

export interface LocalDraft {
  productCode: string | null;
  amount: number | null;
  termMonths: number | null;
  purpose: PurposeCode | null;
  purposeDescription: string;
  form: ApplicationForm;
  bkiConsent: boolean;
}

function draftOf(app: ApplicationView): LocalDraft {
  return {
    productCode: app.product?.code ?? null,
    amount: app.amount,
    termMonths: app.termMonths,
    purpose: app.purpose?.code ?? null,
    purposeDescription: app.purposeDescription ?? '',
    form: app.form ?? {},
    bkiConsent: app.bkiConsent,
  };
}

/** Пути изменённых полей (form.finance.annualRevenue и т. п.) — для снятия ошибок только с них. */
function changedFields(patch: DraftPatch): string[] {
  const out: string[] = [];
  const walk = (prefix: string, value: unknown) => {
    if (value && typeof value === 'object' && !Array.isArray(value)) {
      for (const [k, v] of Object.entries(value)) walk(`${prefix}.${k}`, v);
    } else {
      out.push(prefix);
    }
  };
  for (const [k, v] of Object.entries(patch)) {
    if (k === 'form') walk('form', v);
    else out.push(k);
  }
  return out;
}

/** Слияние частичных изменений формы для очереди автосохранения. */
function mergeForm(a: ApplicationForm = {}, b: ApplicationForm = {}): ApplicationForm {
  const out: ApplicationForm = { ...a };
  for (const [k, v] of Object.entries(b)) {
    const prev = out[k];
    const mergeObjects = (value: JsonNode | undefined): value is Record<string, JsonNode> =>
      typeof value === 'object' && value !== null && !Array.isArray(value);
    out[k] = mergeObjects(v) && mergeObjects(prev) ? { ...prev, ...v } : v;
  }
  return out;
}

function mergePatches(a: DraftPatch, b: DraftPatch): DraftPatch {
  const merged = { ...a, ...b };
  if (a.form || b.form) merged.form = mergeForm(a.form, b.form);
  return merged;
}

function applyPatch(draft: LocalDraft, patch: DraftPatch): LocalDraft {
  const { clearAmount, form, ...fields } = patch;
  return { ...draft, ...fields, amount: clearAmount ? null : patch.amount ?? draft.amount, form: mergeForm(draft.form, form) };
}

/** Локальный черновик и последовательное автосохранение с версией из последнего ответа сервера. */
export function useDraftAutosave(app: ApplicationView, onFieldsChanged: (fields: string[]) => void) {
  const save = useSaveDraft(app.id);
  const { api } = useAuth();
  const [draft, setDraft] = useState<LocalDraft>(() => draftOf(app));
  const [saveState, setSaveState] = useState<'idle' | 'saving' | 'saved' | 'error'>('idle');
  const [saveError, setSaveError] = useState<string | null>(null);
  const [conflict, setConflict] = useState(false);
  const conflicted = useRef(false);
  const recovering = useRef(false);
  const version = useRef(app.version);
  const pending = useRef<DraftPatch>({});
  const timer = useRef<number | undefined>(undefined);
  const inflight = useRef<Promise<boolean> | null>(null);

  /** Отправка накопленных изменений: строго по одной, включая правки во время запроса. */
  const flush = async (): Promise<boolean> => {
    window.clearTimeout(timer.current);
    while (inflight.current) {
      if (!await inflight.current) return false;
    }
    if (conflicted.current) return false;
    const patch = pending.current;
    if (Object.keys(patch).length === 0) return true;
    pending.current = {};
    setSaveState('saving');
    const run = save
      .mutateAsync({ version: version.current, patch })
      .then((res) => {
        version.current = res.version;
        setDraft(applyPatch(draftOf(res), pending.current));
        setSaveState('saved');
        setSaveError(null);
        return true;
      })
      .catch((e: unknown) => {
        pending.current = mergePatches(patch, pending.current);
        conflicted.current = e instanceof ApiError && e.code === 'VERSION_CONFLICT';
        setConflict(conflicted.current);
        setSaveState('error');
        setSaveError(e instanceof ApiError ? e.message : 'Не удалось связаться с сервером. Изменения остались в форме — повторите сохранение');
        return false;
      })
      .finally(() => {
        inflight.current = null;
      });
    inflight.current = run;
    return await run && await flush();
  };
  const flushRef = useRef(flush);
  flushRef.current = flush;

  useEffect(() => {
    if (app.version <= version.current || inflight.current || Object.keys(pending.current).length) return;
    version.current = app.version;
    setDraft(draftOf(app));
  }, [app]);

  const change = (local: Partial<LocalDraft>, patch: DraftPatch) => {
    setDraft((d) => ({ ...d, ...local, form: local.form ? mergeForm(d.form, local.form) : d.form }));
    pending.current = mergePatches(pending.current, patch);
    onFieldsChanged(changedFields(patch));
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => void flush(), 700);
  };

  /** При конфликте пользователь явно подтверждает перенос своих полей на свежую версию. */
  const retry = async () => {
    if (recovering.current) return;
    recovering.current = true;
    window.clearTimeout(timer.current);
    try {
      if (conflicted.current) {
        setSaveState('saving');
        const latest = await unwrap(api.GET('/api/v1/client/applications/{id}', {
          params: { path: { id: app.id } },
        }));
        if (latest.status !== 'DRAFT') throw new ApiError(409, 'DRAFT_LOCKED', 'Заявка уже отправлена. Скопируйте несохранённые данные перед выходом');
        version.current = latest.version;
        setDraft(applyPatch(draftOf(latest), pending.current));
        conflicted.current = false;
        setConflict(false);
      }
      await flush();
    } catch (error) {
      setSaveState('error');
      setSaveError(error instanceof ApiError ? error.message : 'Не удалось связаться с сервером — повторите сохранение');
    } finally { recovering.current = false; }
  };

  const setForm = (form: ApplicationForm) => change({ form }, { form });

  const discardPending = () => {
    window.clearTimeout(timer.current);
    pending.current = {};
  };

  useEffect(() => {
    const persist = () => { void flushRef.current(); };
    const warnUnsaved = (event: BeforeUnloadEvent) => {
      if (!inflight.current && !Object.keys(pending.current).length) return;
      event.preventDefault();
      event.returnValue = '';
    };
    window.addEventListener('beforeunload', warnUnsaved);
    window.addEventListener('pagehide', persist);
    return () => {
      window.removeEventListener('beforeunload', warnUnsaved);
      window.removeEventListener('pagehide', persist);
      persist();
    };
  }, []);

  return { draft, saveState, saveError, conflict, retry, change, setForm, flush, discardPending, currentVersion: () => version.current };
}
