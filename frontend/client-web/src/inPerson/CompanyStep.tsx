import { Button } from '@alfalab/core-components-button';
import { Input } from '@alfalab/core-components-input';
import { useEffect, useState } from 'react';
import { findSalesCompany, useCompanyLookup } from '../hooks/useCompanyLookup';
import { CompanyLookupPreview } from './CompanyLookupPreview';
import { validBusinessInn } from './inn';

type Props = {
  inn: string;
  onInnChange: (value: string) => void;
  onContinue: () => void;
  onCancel: () => void;
};

export function CompanyStep({ inn, onInnChange, onContinue, onCancel }: Props) {
  const [focused, setFocused] = useState(false);
  const { state, search, reset } = useCompanyLookup(findSalesCompany);
  const valid = validBusinessInn(inn);
  const current = state.status !== 'idle' && state.inn === inn ? state : { status: 'idle' as const };
  const canContinue = current.status === 'found' && current.company.active;
  const showError = !valid && inn.length > 0 && (!focused || inn.length >= 12);
  const hint = inn.length === 10 || inn.length === 12
    ? 'Проверьте ИНН: одна или несколько цифр указаны неверно.'
    : 'В ИНН организации 10 цифр, в ИНН предпринимателя — 12.';

  useEffect(() => {
    reset();
    if (!valid) return;
    const timer = window.setTimeout(() => void search(inn), 350);
    return () => window.clearTimeout(timer);
  }, [inn, valid, search, reset]);

  return <form className='sc-stack' onSubmit={event => {
    event.preventDefault();
    if (canContinue) onContinue();
  }}>
    <Input label='ИНН организации или ИП' block inputMode='numeric'
      value={inn} onChange={(_, { value }) => {
        const next = value.replace(/\D/g, '');
        if (next === inn) return;
        reset();
        onInnChange(next);
      }}
      onFocus={() => setFocused(true)} onBlur={() => setFocused(false)}
      hint='Спросите ИНН бизнеса, для которого нужен кредит.'
      error={showError ? hint : undefined} />
    <CompanyLookupPreview state={current} valid={valid} onRetry={() => void search(inn)} />
    <div className='sc-row'>
      <Button type='submit' view='accent' disabled={!canContinue}>Перейти к условиям</Button>
      {inn && <Button type='button' view='text' onClick={onCancel}>Отменить встречу</Button>}
    </div>
  </form>;
}
