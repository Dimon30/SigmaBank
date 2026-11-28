import { Button } from '@alfalab/core-components-button';
import { Input } from '@alfalab/core-components-input';
import { useState } from 'react';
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
  const valid = validBusinessInn(inn);
  const showError = !valid && inn.length > 0 && (!focused || inn.length >= 12);
  const hint = inn.length === 10 || inn.length === 12
    ? 'Проверьте ИНН: одна или несколько цифр указаны неверно.'
    : 'В ИНН организации 10 цифр, в ИНН предпринимателя — 12.';
  return <form className='sc-stack' onSubmit={event => {
    event.preventDefault();
    if (valid && checked) onContinue();
  }}>
    <Input label='ИНН организации или ИП' block inputMode='numeric'
      value={inn} onChange={(_, { value }) => onInnChange(value.replace(/\D/g, ''))}
      onFocus={() => setFocused(true)} onBlur={() => setFocused(false)}
      hint='Спросите ИНН бизнеса, для которого нужен кредит.'
      error={showError ? hint : undefined} />
    <fieldset className='in-person-check'>
      <legend>Сверьте паспорт при встрече</legend>
      <ol>
        <li>Попросите клиента назвать ФИО и дату рождения. Сверьте их с паспортом.</li>
        <li>Сравните фотографию в паспорте с человеком перед вами.</li>
        <li>Сверьте введённый ИНН с реквизитами бизнеса клиента.</li>
      </ol>
      <label className='in-person-checkline'><input type='checkbox' checked={checked} disabled={!valid}
        onChange={e => onCheck(e.target.checked)} />Паспорт сверен, данные совпадают</label>
      <small>Если данные расходятся, уточните их до продолжения. Полномочия представителя проверит банк.</small>
    </fieldset>
    <div><Button type='submit' view='accent' disabled={!valid || !checked}>Перейти к условиям</Button></div>
  </form>;
}
