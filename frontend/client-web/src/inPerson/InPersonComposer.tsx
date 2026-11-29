import { Button } from '@alfalab/core-components-button';
import { Textarea } from '@alfalab/core-components-textarea';
import { ApiError, Card, ErrorPlate, Loading, requestId, type InPersonDraftRequest } from '@smartcredit/shared';
import { useRef, useState, type FormEvent } from 'react';
import { useProducts } from '../api';
import { useCreateAgentDraft } from './api';
import { emptyLoan, LoanFields } from './LoanFields';
import { PassportStep } from './PassportStep';
import './in-person.css';

function ClientInstructions({ onNext }: { onNext: () => void }) {
  return <Card title='Что сказать клиенту'>
    <p role='status' className='in-person-success'>Черновик создан.</p>
    <ol className='in-person-instructions'>
      <li>Откройте SigmaBank самостоятельно и войдите в кабинет своей компании. Если вы впервые в банке, выберите «Зарегистрироваться в SigmaBank».</li>
      <li>После подтверждения полномочий банком откройте «Мои заявки» → «Возможные заявки».</li>
      <li>Проверьте условия, выберите «Продолжить оформление» и отправьте заявку в банк из своего кабинета.</li>
    </ol>
    <div><Button view='accent' onClick={onNext}>Начать следующую встречу</Button></div>
  </Card>;
}

function MeetingForm({ onNext }: { onNext: () => void }) {
  const [step, setStep] = useState<'identity' | 'terms'>('identity');
  const products = useProducts(step === 'terms');
  const create = useCreateAgentDraft();
  const [inn, setInn] = useState('');
  const [checked, setChecked] = useState(false);
  const [loan, setLoan] = useState(emptyLoan);
  const [description, setDescription] = useState('');
  const pendingRequest = useRef<{ signature: string; key: string } | null>(null);
  const product = products.data?.find(p => p.code === loan.productCode);
  const recheckInn = create.error instanceof ApiError &&
    ['COMPANY_NOT_ACTIVE', 'REGISTRY_NOT_FOUND', 'REPRESENTATIVE_NAME_MISSING'].includes(create.error.code);
  const ready = checked && !recheckInn && product && loan.amount != null && loan.amount >= product.minAmount &&
    loan.amount <= product.maxAmount && loan.termMonths != null && product.termOptions.includes(loan.termMonths) &&
    product.purposes.some(item => item.code === loan.purpose);

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!ready || create.isPending || !loan.purpose || loan.amount === null || loan.termMonths === null) return;
    const body: InPersonDraftRequest = { inn, passportChecked: checked, productCode: loan.productCode, purpose: loan.purpose,
      amount: loan.amount, termMonths: loan.termMonths, description: description.trim() || null };
    const signature = JSON.stringify(body);
    if (pendingRequest.current?.signature !== signature) pendingRequest.current = { signature, key: requestId() };
    create.mutate({ body, key: pendingRequest.current.key });
  };

  if (create.isSuccess) return <ClientInstructions onNext={onNext} />;
  if (step === 'identity') return <Card title='ИНН и паспорт' aside={<span className='in-person-step'>Шаг 1 из 2</span>}>
    <PassportStep inn={inn} checked={checked} onCheck={setChecked} onInnChange={value => {
      if (value !== inn) { setInn(value); setChecked(false); }
    }} onContinue={() => setStep('terms')} />
  </Card>;

  return <Card title='Условия кредита' aside={<span className='in-person-step'>Шаг 2 из 2</span>}>
    <form onSubmit={submit}>
      <fieldset disabled={create.isPending} className='in-person-form sc-stack'>
        <div className='in-person-verified'><strong>ИНН {inn}</strong>
          <Button type='button' size={32} view='secondary' onClick={() => { create.reset(); setChecked(false); setStep('identity'); }}>Изменить ИНН</Button>
        </div>
        {products.isPending && <Loading text='Загружаем кредитные продукты…' />}
        {products.error && <><ErrorPlate error={products.error} title='Не удалось загрузить продукты' />
          <Button type='button' size={40} view='secondary' onClick={() => void products.refetch()}>Повторить загрузку</Button></>}
        {products.data && <LoanFields products={products.data} value={loan} onChange={setLoan} />}
        <Textarea label='Описание покупки или задачи' aria-label='Описание покупки или задачи' block maxLength={1000}
          value={description} hint='Необязательно. Здесь указывают только сведения о покупке или задаче бизнеса.'
          onChange={(_, { value }) => setDescription(value)} />
        {create.error && <ErrorPlate error={create.error} title='Не удалось подтвердить создание черновика' />}
        {recheckInn && <p role='status'>Выберите «Изменить ИНН» и сверьте бизнес ещё раз. Введённые условия сохранятся.</p>}
        <div><Button type='submit' view='accent' disabled={!ready || create.isPending} loading={create.isPending}>Создать очный черновик</Button></div>
      </fieldset>
    </form>
  </Card>;
}

export function InPersonComposer() {
  const [meeting, setMeeting] = useState(0);
  return <MeetingForm key={meeting} onNext={() => setMeeting(n => n + 1)} />;
}
