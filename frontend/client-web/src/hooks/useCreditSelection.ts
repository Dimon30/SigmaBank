import { useEffect, useState } from 'react';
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
  const [purpose, setPurpose] = useState<PurposeCode | null>(null);
  const [amount, setAmount] = useState<number | null>(1_500_000);
  const [term, setTerm] = useState(24);
  const [description, setDescription] = useState('');
  const parse = useParseTask();
  useEffect(() => { trackProductEvent(token, 'CREDIT_OPENED'); }, [token]);
  useEffect(() => { if (recommend.data) trackProductEvent(token, 'RECOMMENDATIONS_VIEWED'); }, [token, recommend.data]);

  const validInput = (nextPurpose: PurposeCode | null, nextAmount: number | null, nextTerm: number) => {
    const limits = inputOptions.data;
    return limits != null && nextPurpose != null && nextAmount != null &&
      nextAmount >= limits.minAmount && nextAmount <= limits.maxAmount &&
      nextTerm >= limits.minTermMonths && nextTerm <= limits.maxTermMonths;
  };

  /** Описание своими словами → цель, сумма и срок; если хватает данных — сразу подбираем продукты. */
  const understand = () =>
    parse.mutate(description, {
      onSuccess: (r) => {
        const nextPurpose = r.purpose ?? purpose;
        const nextAmount = r.amount ?? amount;
        const nextTerm = r.termMonths ?? term;
        if (r.purpose) setPurpose(r.purpose);
        if (r.amount) setAmount(r.amount);
        if (r.termMonths) setTerm(nextTerm);
        if (nextPurpose && nextAmount != null && validInput(nextPurpose, nextAmount, nextTerm)) recommend.mutate({ purpose: nextPurpose, amount: nextAmount, termMonths: nextTerm });
      },
    });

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
        purposeDescription: description.trim() || undefined,
      },
      { onSuccess: (app) => navigate(`/applications/${app.id}`) },
    );
  };

  return { purposes, inputOptions, purpose, setPurpose, amount, setAmount, term, setTerm, description, setDescription,
    parse, understand, canSearch, recommendationsCurrent, recommend, createDraft, search, apply };
}

export type CreditSelection = ReturnType<typeof useCreditSelection>;
