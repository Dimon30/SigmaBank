import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router';
import { useAuth, type PurposeCode, type Recommendation } from '@smartcredit/shared';
import { useCreateDraft, useCreditInputOptions, useParseTask, usePurposes, useRecommendations } from '../api';
import { trackProductEvent } from '../analytics';

export function useCreditSelection() {
  const { token, user } = useAuth();
  const navigate = useNavigate();
  const purposes = usePurposes();
  const inputOptions = useCreditInputOptions();
  const recommend = useRecommendations();
  const createDraft = useCreateDraft();
  const storageKey = user ? `sc-credit-selection:${user.id}` : null;
  const [initial] = useState(() => {
    const defaults = { purpose: null as PurposeCode | null, amount: 1_500_000 as number | null, term: 24, description: '' };
    if (!storageKey) return defaults;
    try {
      const saved = JSON.parse(sessionStorage.getItem(storageKey) ?? 'null') as Partial<typeof defaults> | null;
      return {
        purpose: typeof saved?.purpose === 'string' ? saved.purpose as PurposeCode : defaults.purpose,
        amount: saved?.amount === null || (typeof saved?.amount === 'number' && Number.isSafeInteger(saved.amount)) ? saved.amount : defaults.amount,
        term: typeof saved?.term === 'number' && Number.isSafeInteger(saved.term) ? saved.term : defaults.term,
        description: typeof saved?.description === 'string' ? saved.description.slice(0, 2000) : defaults.description,
      };
    } catch { return defaults; }
  });
  const [purpose, setPurposeState] = useState<PurposeCode | null>(initial.purpose);
  const [amount, setAmountState] = useState<number | null>(initial.amount);
  const [term, setTermState] = useState(initial.term);
  const [description, setDescriptionState] = useState(initial.description);
  const selectionRef = useRef({ purpose, amount, term, description });
  useEffect(() => {
    if (!storageKey) return;
    try { sessionStorage.setItem(storageKey, JSON.stringify(selectionRef.current)); } catch { /* Selection remains available until navigation. */ }
  }, [storageKey, purpose, amount, term, description]);
  const setPurpose = (value: PurposeCode | null) => {
    selectionRef.current = { ...selectionRef.current, purpose: value };
    setPurposeState(value);
  };
  const setAmount = (value: number | null) => {
    selectionRef.current = { ...selectionRef.current, amount: value };
    setAmountState(value);
  };
  const setTerm = (value: number) => {
    selectionRef.current = { ...selectionRef.current, term: value };
    setTermState(value);
  };
  const setDescription = (value: string) => {
    selectionRef.current = { ...selectionRef.current, description: value };
    setDescriptionState(value);
  };
  const parse = useParseTask();
  useEffect(() => { trackProductEvent(token, 'CREDIT_OPENED'); }, [token]);
  useEffect(() => { if (recommend.data) trackProductEvent(token, 'RECOMMENDATIONS_VIEWED'); }, [token, recommend.data]);

  const validInput = (nextPurpose: PurposeCode | null, nextAmount: number | null, nextTerm: number, nextDescription: string) => {
    const limits = inputOptions.data;
    return limits != null && nextPurpose != null && nextAmount != null &&
      (nextPurpose !== 'OTHER' || Boolean(nextDescription.trim())) &&
      Number.isSafeInteger(nextAmount) && Number.isSafeInteger(nextTerm) &&
      Number.isFinite(limits.minAmount) && Number.isFinite(limits.maxAmount) &&
      Number.isSafeInteger(limits.minTermMonths) && Number.isSafeInteger(limits.maxTermMonths) &&
      nextAmount >= limits.minAmount && nextAmount <= limits.maxAmount &&
      nextTerm >= limits.minTermMonths && nextTerm <= limits.maxTermMonths;
  };

  /** Описание своими словами → цель, сумма и срок; если хватает данных — сразу подбираем продукты. */
  const understand = () => {
    const snapshot = { ...selectionRef.current };
    parse.mutate(snapshot.description, {
      onSuccess: (r) => {
        const current = selectionRef.current;
        if (current.purpose !== snapshot.purpose || current.amount !== snapshot.amount
          || current.term !== snapshot.term || current.description !== snapshot.description) return;
        const nextPurpose = r.purpose ?? snapshot.purpose;
        const nextAmount = r.amount ?? snapshot.amount;
        const nextTerm = r.termMonths ?? snapshot.term;
        if (r.purpose !== null) setPurpose(r.purpose);
        if (r.amount !== null) setAmount(r.amount);
        if (r.termMonths !== null) setTerm(nextTerm);
        if (nextPurpose && nextAmount != null && validInput(nextPurpose, nextAmount, nextTerm, current.description)) recommend.mutate({ purpose: nextPurpose, amount: nextAmount, termMonths: nextTerm });
      },
    });
  };

  const canSearch = validInput(purpose, amount, term, description);
  const recommendationsCurrent = canSearch && !recommend.isPending && recommend.variables?.purpose === purpose
    && recommend.variables?.amount === amount && recommend.variables?.termMonths === term;

  const search = () => {
    if (purpose && amount != null && canSearch) recommend.mutate({ purpose, amount, termMonths: term });
  };

  const openDraft = (app: { id: string }) => {
    if (storageKey) {
      try { sessionStorage.removeItem(storageKey); } catch { /* Ignore unavailable session storage. */ }
    }
    navigate(`/applications/${app.id}`);
  };

  const apply = (r: Recommendation) => {
    if (!recommendationsCurrent || !recommend.variables || !r.available || createDraft.isPending) return;
    createDraft.mutate(
      {
        productCode: r.product.code,
        amount: r.amount,
        termMonths: r.termMonths,
        purpose: recommend.variables.purpose,
        ...(description.trim() ? { purposeDescription: description.trim() } : {}),
      },
      { onSuccess: openDraft },
    );
  };

  const previousDraft = createDraft.variables;
  const customPurposeChanged = previousDraft != null && (previousDraft.purpose === 'OTHER' || purpose === 'OTHER')
    && (purpose !== previousDraft.purpose || previousDraft.purposeDescription !== description.trim());
  const { isError: createFailed, reset: resetCreate } = createDraft;
  useEffect(() => {
    if (createFailed && customPurposeChanged) resetCreate();
  }, [createFailed, customPurposeChanged, resetCreate]);

  const retryCreateDraft = () => {
    if (previousDraft && !createDraft.isPending && !customPurposeChanged) createDraft.mutate(previousDraft, { onSuccess: openDraft });
  };

  return { purposes, inputOptions, purpose, setPurpose, amount, setAmount, term, setTerm, description, setDescription,
    parse, understand, canSearch, recommendationsCurrent, recommend, createDraft, search, apply, retryCreateDraft };
}

export type CreditSelection = ReturnType<typeof useCreditSelection>;
