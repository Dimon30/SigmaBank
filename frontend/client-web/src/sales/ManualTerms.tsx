import { Button } from '@alfalab/core-components-button';
import { Input } from '@alfalab/core-components-input';
import { Textarea } from '@alfalab/core-components-textarea';
import { ErrorPlate } from '@smartcredit/shared';
import { useMutation } from '@tanstack/react-query';
import { useState } from 'react';
import { useSalesActions, type SalesCard, type SalesPatch } from './api';
import { readAmount, readTerm } from './terms';

function inputs(card: SalesCard) {
  return {
    version: card.version, amount: card.amount?.toString() ?? '',
    termMonths: card.termMonths?.toString() ?? '', purposeDescription: card.purposeDescription ?? '',
  };
}

function editedPatch(card: SalesCard, form: ReturnType<typeof inputs>): SalesPatch | null {
  const patch: SalesPatch = { version: form.version };
  if (form.amount !== (card.amount?.toString() ?? '')) {
    const amount = readAmount(form.amount);
    if (amount == null) return null;
    patch.amount = amount;
  }
  if (form.termMonths !== (card.termMonths?.toString() ?? '')) {
    const term = readTerm(form.termMonths);
    if (term == null) return null;
    patch.termMonths = term;
  }
  if (form.purposeDescription !== (card.purposeDescription ?? '')) patch.purposeDescription = form.purposeDescription.trim();
  return patch;
}

export function ManualTerms({ card, onAssistant, onSaved }: {
  card: SalesCard; onAssistant: () => void; onSaved: (message: string) => void;
}) {
  const actions = useSalesActions(card.id);
  const [local, setLocal] = useState<ReturnType<typeof inputs> | null>(null);
  const save = useMutation({ mutationFn: actions.save, onSuccess: () => { setLocal(null); onSaved('Изменения сохранены'); } });
  const handoff = useMutation({ mutationFn: actions.handoff, onSuccess: () => onSaved('Черновик передан клиенту на проверку') });
  const form = local ?? inputs(card);
  const patch = editedPatch(card, form);
  const dirty = !!local && (patch === null || Object.keys(patch).length > 1);
  const stale = !!local && local.version !== card.version;
  const busy = save.isPending || handoff.isPending;
  const update = (field: 'amount' | 'termMonths' | 'purposeDescription', value: string) => {
    setLocal({ ...form, [field]: value });
    onSaved('');
  };
  return <div className='sc-stack'>
    <div className='sc-grid sc-grid--2'>
      <Input block aria-label='Сумма, ₽' label='Сумма, ₽' inputMode='decimal' disabled={busy} value={form.amount}
        onChange={(_, { value }) => update('amount', value)} />
      <Input block aria-label='Срок, мес.' label='Срок, мес.' inputMode='numeric' disabled={busy} value={form.termMonths}
        onChange={(_, { value }) => update('termMonths', value)} />
    </div>
    <Textarea block aria-label='Описание цели' label='Описание цели' maxLength={2000} disabled={busy} value={form.purposeDescription}
      onChange={(_, { value }) => update('purposeDescription', value)} />
    {stale && <p role='alert'>Черновик изменился. Скопируйте свои правки и загрузите актуальные значения.</p>}
    {!patch && <p role='alert'>Допустимая сумма — от 1 до 500 млн ₽ с точностью до копеек, срок — от 1 до 120 месяцев.</p>}
    <div className='sc-row'>
      <Button view='accent' loading={save.isPending} disabled={busy || !dirty || !patch || stale}
        onClick={() => { if (patch) save.mutate(patch); }}>Сохранить в черновик</Button>
      <Button view='secondary' disabled={busy || dirty || stale} onClick={onAssistant}>ИИ-помощник</Button>
      {(dirty || stale) && <Button view='text' disabled={busy} onClick={() => { setLocal(null); save.reset(); }}>Сбросить свои правки</Button>}
    </div>
    <div><Button view='secondary' disabled={busy || dirty || stale} loading={handoff.isPending}
      onClick={() => handoff.mutate(card.version)}>Передать клиенту на проверку</Button></div>
    {save.error && <ErrorPlate error={save.error} title='Не удалось сохранить черновик' />}
    {handoff.error && <ErrorPlate error={handoff.error} title='Не удалось передать заявку' />}
  </div>;
}
