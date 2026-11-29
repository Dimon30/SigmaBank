import { Button } from '@alfalab/core-components-button';
import { Textarea } from '@alfalab/core-components-textarea';
import { ApiError, Card, ErrorPlate, Loading, requestId, type InPersonDraftRequest } from '@smartcredit/shared';
import { useRef, useState, type FormEvent } from 'react';
import { useProducts } from '../api';
import { useCatalog } from '../orderCheckout/api';
import { CatalogOrderItems, catalogLines } from './CatalogOrderItems';
import { useCreateAgentDraft } from './api';
import { emptyLoan, LoanFields } from './LoanFields';
import { MeetingInstructions } from './MeetingInstructions';
import { PassportStep } from './PassportStep';
import { PaymentEstimate } from './PaymentEstimate';
import { PurchaseOrderFields } from './PurchaseOrderFields';
import { emptyOrder, orderAmounts, purchaseOrder, type MeetingRole } from './purchaseOrder';
import './in-person.css';

function MeetingForm({ onNext }: { onNext: () => void }) {
  const [step, setStep] = useState<'identity' | 'terms'>('identity');
  const [role, setRole] = useState<MeetingRole>('director');
  const products = useProducts(step === 'terms');
  const create = useCreateAgentDraft();
  const [inn, setInn] = useState('');
  const [checked, setChecked] = useState(false);
  const termsInn = useRef('');
  const [loan, setLoan] = useState(emptyLoan);
  const [order, setOrder] = useState(emptyOrder);
  const [fromCatalog, setFromCatalog] = useState(false);
  const [quantities, setQuantities] = useState<Record<string, number>>({});
  const catalog = useCatalog(step === 'terms' && fromCatalog);
  const lines = catalogLines(catalog.data, quantities);
  const selected = lines.filter(line => line.quantity > 0)
    .map(({ sku, name, quantity, unitPriceRub }) => ({ sku, name, quantity, unitPriceRub }));
  const effectiveOrder = fromCatalog ? {
    ...order, item: 'Оборудование по каталогу',
    price: catalog.data && !catalog.error ? String(selected.reduce((sum, line) => sum + line.quantity * line.unitPriceRub, 0)) : '',
  } : order;
  const [description, setDescription] = useState('');
  const pendingRequest = useRef<{ signature: string; key: string } | null>(null);

  const purchaser = role === 'purchaser';
  const buying = purchaser || fromCatalog;
  const purchase = buying ? purchaseOrder(effectiveOrder, fromCatalog ? selected : []) : null;
  const amount = buying ? orderAmounts(effectiveOrder).financing : loan.amount;
  const product = products.data?.find(p => p.code === loan.productCode);
  const validAmount = amount !== null && product && amount >= product.minAmount && amount <= product.maxAmount;
  const validTerm = loan.termMonths !== null && product?.termOptions.includes(loan.termMonths);
  const recheckInn = create.error instanceof ApiError &&
    ['COMPANY_NOT_ACTIVE', 'REGISTRY_NOT_FOUND', 'REPRESENTATIVE_NAME_MISSING'].includes(create.error.code);
  const staleCatalog = fromCatalog && create.error instanceof ApiError && create.error.code === 'CATALOG_CHANGED';
  const validIdentity = (purchaser || checked) && (!buying || purchase !== null);
  const ready = validIdentity && !staleCatalog && !recheckInn && validAmount && validTerm && product?.purposes.some(p => p.code === loan.purpose);

  const clearTerms = () => {
    pendingRequest.current = null;
    setLoan(emptyLoan);
    setOrder(emptyOrder);
    setFromCatalog(false);
    setQuantities({});
    setDescription('');
  };

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!ready || create.isPending || !loan.purpose || amount === null || loan.termMonths === null) return;
    const body: InPersonDraftRequest = {
      inn, passportChecked: !purchaser && checked, productCode: loan.productCode, purpose: loan.purpose,
      amount, termMonths: loan.termMonths, description: description.trim() || null, purchaseOrder: purchase,
    };
    const signature = JSON.stringify(body);
    if (pendingRequest.current?.signature !== signature) pendingRequest.current = { signature, key: requestId() };
    create.mutate({ body, key: pendingRequest.current.key });
  };

  if (create.isSuccess) return <MeetingInstructions role={role} onNext={onNext} />;
  if (step === 'identity') return <Card title='Очная встреча' aside={<span className='in-person-step'>Шаг 1 из 2</span>}>
    <PassportStep inn={inn} role={role} checked={checked} onCheck={setChecked}
      onInnChange={next => { setChecked(false); setInn(next); }}
      onRoleChange={next => { clearTerms(); setChecked(false); setRole(next); }}
      onContinue={() => {
        if (termsInn.current !== inn) clearTerms();
        termsInn.current = inn;
        setStep('terms');
      }} onCancel={onNext} />
  </Card>;

  return <Card title={purchaser ? 'Заказ для директора' : 'Условия кредита'} aside={<span className='in-person-step'>Шаг 2 из 2</span>}>
    <form onSubmit={submit}>
      <fieldset disabled={create.isPending} className='in-person-form sc-stack'>
        <div className='in-person-verified'><strong>ИНН {inn}</strong>
          <Button type='button' size={32} view='secondary' onClick={() => { create.reset(); setChecked(false); setStep('identity'); }}>Изменить ИНН</Button>
        </div>
        <label className='in-person-field'>Состав заказа
          <select value={fromCatalog ? 'catalog' : 'single'} onChange={event => {
            const enabled = event.target.value === 'catalog';
            setFromCatalog(enabled);
            setLoan(enabled ? { ...emptyLoan, productCode: 'INVESTMENT', purpose: 'EQUIPMENT' } : emptyLoan);
            create.reset();
          }}>
            <option value='single'>{purchaser ? 'Единый предмет и цена' : 'Условия кредита без заказа'}</option>
            <option value='catalog'>Комплектация из каталога</option>
          </select>
        </label>
        {fromCatalog && <CatalogOrderItems catalog={catalog} lines={lines}
          onChange={(sku, quantity) => { setQuantities(current => ({ ...current, [sku]: quantity })); create.reset(); }} />}
        {buying && <PurchaseOrderFields value={effectiveOrder} product={product} fromCatalog={fromCatalog}
          onChange={next => setOrder(fromCatalog ? { ...order, ownContribution: next.ownContribution } : next)} />}
        {products.isPending && <Loading text='Загружаем кредитные продукты…' />}
        {products.error && <><ErrorPlate error={products.error} title='Не удалось загрузить продукты' />
          <Button type='button' size={40} view='secondary' onClick={() => void products.refetch()}>Повторить загрузку</Button></>}
        {products.data && <LoanFields products={products.data} value={loan} onChange={setLoan} showAmount={!buying} fixedProduct={fromCatalog} />}
        {buying && validAmount && validTerm && loan.termMonths !== null &&
          <PaymentEstimate code={loan.productCode} amount={amount} termMonths={loan.termMonths} />}
        {!buying && <Textarea label='Описание покупки или задачи' aria-label='Описание покупки или задачи' block maxLength={1000}
          value={description} hint='Необязательно. Здесь указывают только сведения о покупке или задаче бизнеса.'
          onChange={(_, { value }) => setDescription(value)} />}
        {create.error && <ErrorPlate error={create.error} title={purchaser ? 'Не удалось сохранить заказ' : 'Не удалось подтвердить создание черновика'} />}
        {staleCatalog && <Button type='button' view='secondary' loading={catalog.isFetching} onClick={async () => {
          const result = await catalog.refetch();
          if (result.isSuccess) create.reset();
        }}>Обновить комплектацию</Button>}
        {recheckInn && <p role='status'>Выберите «Изменить ИНН» и сверьте бизнес ещё раз. Если ИНН останется прежним, введённые условия сохранятся.</p>}
        <div className='sc-row'>
          <Button type='submit' view='accent' disabled={!ready || create.isPending} loading={create.isPending}>
            {purchaser ? 'Сохранить заказ для директора' : 'Создать очный черновик'}
          </Button>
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
