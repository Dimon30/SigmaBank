import { Button } from '@alfalab/core-components-button';
import { Input } from '@alfalab/core-components-input';
import { Textarea } from '@alfalab/core-components-textarea';
import { Card, ErrorPlate, Loading, requestId, type InPersonDraftRequest } from '@smartcredit/shared';
import { useRef, useState, type FormEvent } from 'react';
import { useProducts } from '../api';
import { useCreateAgentDraft } from './api';
import { emptyLoan, LoanFields } from './LoanFields';
import './in-person.css';

function DraftForm({ onClose }: { onClose: () => void }) {
  const products = useProducts();
  const create = useCreateAgentDraft();
  const [inn, setInn] = useState('');
  const [loan, setLoan] = useState(emptyLoan);
  const [description, setDescription] = useState('');
  const [passportChecked, setPassportChecked] = useState(false);
  const pendingRequest = useRef<{ signature: string; key: string } | null>(null);
  const product = products.data?.find(p => p.code === loan.productCode);
  const validInn = /^(?:\d{10}|\d{12})$/.test(inn);
  const ready = validInn && passportChecked && product && loan.amount != null &&
    loan.amount >= product.minAmount && loan.amount <= product.maxAmount &&
    loan.termMonths != null && product.termOptions.includes(loan.termMonths) && loan.purpose;
  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!ready || create.isPending || !loan.purpose || loan.amount === null || loan.termMonths === null) return;
    const body: InPersonDraftRequest = { inn, passportChecked, productCode: loan.productCode, purpose: loan.purpose,
      amount: loan.amount, termMonths: loan.termMonths, description: description.trim() || null };
    const signature = JSON.stringify(body);
    if (pendingRequest.current?.signature !== signature) pendingRequest.current = { signature, key: requestId() };
    create.mutate({ body, key: pendingRequest.current.key });
  };

  if (create.isSuccess) return <div className='sc-stack'>
    <p role='status'>Черновик создан. После подтверждения полномочий клиент увидит его в разделе «Мои заявки» → «Возможные заявки».</p>
    <Button size={40} view='secondary' onClick={onClose}>Готово</Button>
  </div>;

  return <form onSubmit={submit}>
    <fieldset disabled={create.isPending} className='in-person-form sc-stack'>
      <Input label='ИНН организации или ИП' block inputMode='numeric' maxLength={12}
        value={inn} hint='Для организации введите 10 цифр, для ИП — 12.'
        onChange={(_, { value }) => { setInn(value.replace(/\D/g, '')); setPassportChecked(false); }} />
      {products.isPending && <Loading text='Загружаем кредитные продукты…' />}
      {products.error && <><ErrorPlate error={products.error} title='Не удалось загрузить продукты' />
        <Button type='button' size={40} view='secondary' onClick={() => void products.refetch()}>Повторить загрузку</Button></>}
      {products.data && <LoanFields products={products.data} value={loan} onChange={setLoan} />}
      <Textarea label='Описание покупки или задачи' aria-label='Описание покупки или задачи' block maxLength={1000} value={description}
        hint='Необязательно. Здесь указывают только сведения о покупке или задаче бизнеса.'
        onChange={(_, { value }) => setDescription(value)} />
      <div className='in-person-check sc-stack'>
        <strong>Сверьте паспорт при клиенте</strong>
        <p>Попросите представиться и назвать дату рождения. Сверьте ФИО и дату рождения с паспортом, фотографию — с человеком перед вами, а ИНН — с реквизитами его бизнеса.</p>
        <label className='in-person-checkline'><input type='checkbox' checked={passportChecked} disabled={!validInn}
          onChange={e => setPassportChecked(e.target.checked)} />Паспорт сверен, данные совпадают</label>
        <small>При расхождении уточните данные. Полномочия представителя подтверждает банк.</small>
      </div>
      {create.error && <ErrorPlate error={create.error} title='Не удалось подтвердить создание черновика' />}
      <div className='sc-row'>
        <Button type='submit' view='accent' disabled={!ready || create.isPending} loading={create.isPending}>Создать очный черновик</Button>
        <Button type='button' view='secondary' onClick={onClose}>Отмена</Button>
      </div>
    </fieldset>
  </form>;
}

export function InPersonComposer() {
  const [open, setOpen] = useState(false);
  return <Card title='Очное оформление'>
    {open ? <DraftForm onClose={() => setOpen(false)} /> :
      <Button view='accent' size={40} onClick={() => setOpen(true)}>Подготовить черновик</Button>}
  </Card>;
}
