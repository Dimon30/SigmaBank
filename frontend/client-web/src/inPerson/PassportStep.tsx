import { Button } from '@alfalab/core-components-button';
import { Input } from '@alfalab/core-components-input';
import { useEffect, useState } from 'react';
import { findSalesCompany, useCompanyLookup } from '../hooks/useCompanyLookup';
import { CompanyLookupPreview } from './CompanyLookupPreview';
import type { MeetingRole } from './purchaseOrder';
import { validBusinessInn } from './inn';

type Props = {
  role: MeetingRole;
  onRoleChange: (next: MeetingRole) => void;
  onCancel: () => void;
  inn: string;
  checked: boolean;
  onInnChange: (value: string) => void;
  onCheck: (value: boolean) => void;
  onContinue: () => void;
};

export function PassportStep({ role, onRoleChange, inn, checked, onInnChange, onCheck, onContinue, onCancel }: Props) {
  const [focused, setFocused] = useState(false);
  const { state, search, reset } = useCompanyLookup(findSalesCompany);
  const valid = validBusinessInn(inn);
  const current = state.status !== 'idle' && state.inn === inn ? state : { status: 'idle' as const };
  const canCheck = current.status === 'found' && current.company.active && Boolean(current.company.representativeName?.trim());
  const director = role === 'director';
  const canContinue = director ? canCheck && checked : current.status === 'found' && current.company.active;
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
    if (canContinue) onContinue();
  }}>
    <fieldset className='in-person-check'>
      <legend>Кто пришёл на встречу?</legend>
      <div className='in-person-roles'>
        <label><input type='radio' name='meeting-role' checked={director} onChange={() => onRoleChange('director')} />Директор или ИП</label>
        <label><input type='radio' name='meeting-role' checked={!director} onChange={() => onRoleChange('purchaser')} />Закупщик</label>
      </div>
      {!director && <p>Закупщик выбирает покупку. Условия заказа получит директор в кабинете компании.</p>}
    </fieldset>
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
    <CompanyLookupPreview state={current} valid={valid} showRepresentative={director} onRetry={() => void search(inn)} />
    {director && <fieldset className='in-person-check'>
      <legend>Сверка ФИО</legend>
      <p>Сравните ФИО в карточке по ИНН с ФИО в паспорте клиента.</p>
      <label className='in-person-checkline'><input type='checkbox' checked={canCheck && checked} disabled={!canCheck}
        onChange={e => onCheck(e.target.checked)} />ФИО в паспорте совпадает с ФИО из реестра</label>
      <small>Если ФИО различаются, завершите встречу без создания черновика.</small>
    </fieldset>}
    <div className='sc-row'>
      <Button type='submit' view='accent' disabled={!canContinue}>Перейти к условиям</Button>
      {inn && <Button type='button' view='text' onClick={onCancel}>Отменить встречу</Button>}
    </div>
  </form>;
}
