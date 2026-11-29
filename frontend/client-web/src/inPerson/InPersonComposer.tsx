import { Button } from '@alfalab/core-components-button';
import { ApiError, Card, ErrorPlate, Loading, requestId, type InPersonDraftRequest } from '@smartcredit/shared';
import { useRef, useState, type FormEvent } from 'react';
import { useProducts } from '../api';
import { useCreateAgentDraft } from './api';
import { CompanyStep } from './CompanyStep';
import { emptyLoan, LoanFields } from './LoanFields';
import { MeetingInstructions } from './MeetingInstructions';
import { PaymentEstimate } from './PaymentEstimate';
import { PurchaseOrderFields } from './PurchaseOrderFields';
import { emptyOrder, orderAmounts, purchaseOrder } from './purchaseOrder';
import './in-person.css';

function MeetingForm({ onNext }: { onNext: () => void }) {
  const [step, setStep] = useState<'company' | 'terms'>('company');
  const products = useProducts(step === 'terms');
  const create = useCreateAgentDraft();
  const [inn, setInn] = useState('');
  const termsInn = useRef('');
  const [loan, setLoan] = useState(emptyLoan);
  const [order, setOrder] = useState(emptyOrder);
  const pendingRequest = useRef<{ signature: string; key: string } | null>(null);

  const purchase = purchaseOrder(order);
  const amount = orderAmounts(order).financing;
  const product = products.data?.find(p => p.code === loan.productCode);
  const validAmount = amount !== null && product && amount >= product.minAmount && amount <= product.maxAmount;
  const validTerm = loan.termMonths !== null && product?.termOptions.includes(loan.termMonths);
  const recheckInn = create.error instanceof ApiError && ['COMPANY_NOT_ACTIVE', 'REGISTRY_NOT_FOUND'].includes(create.error.code);
  const description = loan.purpose === 'OTHER' ? loan.otherPurpose.trim() : '';
  const validPurpose = product?.purposes.some(p => p.code === loan.purpose) && (loan.purpose !== 'OTHER' || description !== '');
  const ready = purchase !== null && !recheckInn && validAmount && validTerm && validPurpose;

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!ready || !purchase || create.isPending || !loan.purpose || amount === null || loan.termMonths === null) return;
    const body: InPersonDraftRequest = {
      inn, productCode: loan.productCode, purpose: loan.purpose, amount,
      termMonths: loan.termMonths, description: description || null, purchaseOrder: purchase,
    };
    const signature = JSON.stringify(body);
    if (pendingRequest.current?.signature !== signature) pendingRequest.current = { signature, key: requestId() };
    create.mutate({ body, key: pendingRequest.current.key });
  };

  if (create.isSuccess) return <MeetingInstructions draft={create.data} onNext={onNext} />;
  if (step === 'company') return <Card title='Очная встреча' aside={<span className='in-person-step'>Шаг 1 из 2</span>}>
    <CompanyStep inn={inn} onInnChange={setInn} onCancel={onNext} onContinue={() => {
      if (termsInn.current !== inn) {
        pendingRequest.current = null;
        setLoan(emptyLoan);
        setOrder(emptyOrder);
      }
      termsInn.current = inn;
      setStep('terms');
    }} />
  </Card>;

  return <Card title='Условия финансирования' aside={<span className='in-person-step'>Шаг 2 из 2</span>}>
    <form onSubmit={submit}>
      <fieldset disabled={create.isPending} className='in-person-form sc-stack'>
        <div className='in-person-verified'><strong>ИНН {inn}</strong>
          <Button type='button' size={32} view='secondary' onClick={() => { create.reset(); setStep('company'); }}>Изменить ИНН</Button>
        </div>
        <PurchaseOrderFields value={order} product={product} onChange={setOrder} />
        {products.isPending && <Loading text='Загружаем кредитные продукты…' />}
        {products.error && <><ErrorPlate error={products.error} title='Не удалось загрузить продукты' />
          <Button type='button' size={40} view='secondary' onClick={() => void products.refetch()}>Повторить загрузку</Button></>}
        {products.data && <LoanFields products={products.data} value={loan} onChange={setLoan} />}
        {validAmount && validTerm && loan.termMonths !== null &&
          <PaymentEstimate code={loan.productCode} amount={amount} termMonths={loan.termMonths} />}
        {create.error && <ErrorPlate error={create.error} title='Не удалось сохранить заказ' />}
        {recheckInn && <p role='status'>Выберите «Изменить ИНН» и сверьте компанию ещё раз. Если ИНН останется прежним, введённые условия сохранятся.</p>}
        <div className='sc-row'>
          <Button type='submit' view='accent' disabled={!ready || create.isPending} loading={create.isPending}>Сохранить заказ для компании</Button>
          <Button type='button' view='text' onClick={onNext}>Отменить встречу</Button>
        </div>
      </fieldset>
    </form>
  </Card>;
}

export function InPersonComposer() {
  const [meeting, setMeeting] = useState(0);
  return <MeetingForm key={meeting} onNext={() => setMeeting(n => n + 1)} />;
}
