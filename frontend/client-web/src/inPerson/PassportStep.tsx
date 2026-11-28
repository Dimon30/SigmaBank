import { Button } from '@alfalab/core-components-button';
import { Input } from '@alfalab/core-components-input';
import { useEffect, useState } from 'react';
import { findSalesCompany, useCompanyLookup } from '../hooks/useCompanyLookup';
import { CompanyLookupPreview } from './CompanyLookupPreview';
import { validBusinessInn } from './inn';

type Props = {
  inn: string;
  checked: boolean;
  onInnChange: (value: string) => void;
  onCheck: (value: boolean) => void;
  onContinue: () => void;
};

export function PassportStep({ inn, checked, onInnChange, onCheck, onContinue }: Props) {
  const [focused, setFocused] = useState(false);
  const { state, search, reset } = useCompanyLookup(findSalesCompany);
  const valid = validBusinessInn(inn);
  const current = state.status !== 'idle' && state.inn === inn ? state : { status: 'idle' as const };
  const canCheck = current.status === 'found' && current.company.active;
  const showError = !valid && inn.length > 0 && (!focused || inn.length >= 12);
  const hint = inn.length === 10 || inn.length === 12
    ? 'Проверьте ИНН: одна или несколько цифр указаны неверно.'
    : 'В ИНН организации 10 цифр, в ИНН предпринимателя — 12.';

  useEffect(() => {
    reset();
    onCheck(false);
    if (!valid) return;
    const timer = window.setTimeout(() => void search(inn), 350);
    return () => window.clearTimeout(timer);
  }, [inn, valid, search, reset, onCheck]);

  return <form className='sc-stack' onSubmit={event => {
    event.preventDefault();
    if (canCheck && checked) onContinue();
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
    <fieldset className='in-person-check'>
      <legend>Сверьте паспорт при встрече</legend>
      <ol>
        <li>Уточните, для какого бизнеса нужен кредит. Сверьте название и ИНН с реквизитами клиента.</li>
        <li>Попросите клиента назвать ФИО и дату рождения. Сверьте их с паспортом, а фотографию — с человеком перед вами.</li>
        <li>Если клиент представился руководителем или ИП и в реестре есть ФИО, сравните его с паспортом.</li>
      </ol>
      <label className='in-person-checkline'><input type='checkbox' checked={canCheck && checked} disabled={!canCheck}
        onChange={e => onCheck(e.target.checked)} />Паспорт сверен, данные совпадают</label>
      <small>При расхождении уточните данные. Полномочия представителя проверит банк.</small>
    </fieldset>
    <div><Button type='submit' view='accent' disabled={!canCheck || !checked}>Перейти к условиям</Button></div>
  </form>;
}
