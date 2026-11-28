import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router';
import { useAuth, type PurposeCode, type Recommendation } from '@smartcredit/shared';
import { useCreateDraft, useCreditInputOptions, useParseTask, usePurposes, useRecommendations } from '../api';
import { trackProductEvent } from '../analytics';

export function useCreditSelection() {
  const { token } = useAuth();
  const navigate = useNavigate();
  const purposes = usePurposes();
  const inputOptions = useCreditInputOptions();
  const recommend = useRecommendations();
  const createDraft = useCreateDraft();
  const [purpose, setPurposeState] = useState<PurposeCode | null>(null);
  const [amount, setAmountState] = useState<number | null>(1_500_000);
  const [term, setTermState] = useState(24);
  const [description, setDescriptionState] = useState('');
  const selectionRef = useRef({ purpose, amount, term, description });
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

  const validInput = (nextPurpose: PurposeCode | null, nextAmount: number | null, nextTerm: number) => {
    const limits = inputOptions.data;
    return limits != null && nextPurpose != null && nextAmount != null &&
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
        if (nextPurpose && nextAmount != null && validInput(nextPurpose, nextAmount, nextTerm)) recommend.mutate({ purpose: nextPurpose, amount: nextAmount, termMonths: nextTerm });
      },
    });
  };

  const canSearch = validInput(purpose, amount, term);
  const recommendationsCurrent = !recommend.isPending && recommend.variables?.purpose === purpose
    && recommend.variables?.amount === amount && recommend.variables?.termMonths === term;

  const search = () => {
    if (purpose && amount != null && canSearch) recommend.mutate({ purpose, amount, termMonths: term });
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
      { onSuccess: (app) => navigate(`/applications/${app.id}`) },
    );
  };

  return { purposes, inputOptions, purpose, setPurpose, amount, setAmount, term, setTerm, description, setDescription,
    parse, understand, canSearch, recommendationsCurrent, recommend, createDraft, search, apply };
}

export type CreditSelection = ReturnType<typeof useCreditSelection>;
