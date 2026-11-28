import { Button } from '@alfalab/core-components-button';
import { ErrorPlate, Fact, formatMoney, formatMonths, Loading, useAuth } from '@smartcredit/shared';
import { useEffect, useState, type ReactNode } from 'react';
import { useProducts } from '../api';
import { MoneyField } from '../components/MoneyField';
import { useOrderQuote, type Financing, type Order } from './api';

type Terms = { ownFundsRub: number | null; termMonths: number };
const initial: Terms = { ownFundsRub: 0, termMonths: 60 };

function readTerms(key: string): Terms {
  try {
    const saved: unknown = JSON.parse(sessionStorage.getItem(key) ?? 'null');
    if (saved && typeof saved === 'object' && 'ownFundsRub' in saved && 'termMonths' in saved
        && typeof saved.ownFundsRub === 'number' && Number.isFinite(saved.ownFundsRub)
        && typeof saved.termMonths === 'number' && Number.isInteger(saved.termMonths)) {
      return { ownFundsRub: saved.ownFundsRub, termMonths: saved.termMonths };
    }
  } catch { /* Без сохранённых условий начинаем расчёт заново. */ }
  return initial;
}

export function FinancingForm({ order, children }: {
  order: Order;
  children: (terms: Financing, ready: boolean) => ReactNode;
}) {
  const { user } = useAuth();
  const storageKey = 'sigma:order-calculation:' + order.id;
  const [terms, setTerms] = useState<Terms>(() => readTerms(storageKey));
  const { ownFundsRub, termMonths } = terms;
  const amount = Math.round((order.totalRub - (ownFundsRub ?? 0)) * 100) / 100;
  const [stableAmount, setStableAmount] = useState(amount);
  const products = useProducts();
  const product = products.data?.find((item) => item.code === 'INVESTMENT');
  const validAmount = product && ownFundsRub != null && ownFundsRub >= 0
    && Number.isSafeInteger(Math.round(ownFundsRub * 100))
    && amount >= product.minAmount && amount <= product.maxAmount;
  const validTerm = Boolean(product?.termOptions.includes(termMonths));
  const quote = useOrderQuote(stableAmount, termMonths, Boolean(validAmount) && validTerm && amount === stableAmount);
  const ready = Boolean(validAmount) && validTerm && !quote.error && quote.data?.amount === amount && quote.data.termMonths === termMonths;
  const update = (change: Partial<Terms>) => {
    const updated = { ...terms, ...change };
    setTerms(updated);
    try { sessionStorage.setItem(storageKey, JSON.stringify(updated)); } catch { /* Расчёт работает и без хранения. */ }
  };
  useEffect(() => {
    const handle = setTimeout(() => setStableAmount(amount), 250);
    return () => clearTimeout(handle);
  }, [amount]);

  return <div className='sc-stack'>
    <div className='sc-grid sc-grid--2'>
      <MoneyField label='Собственные средства' value={ownFundsRub} onChange={(value) => update({ ownFundsRub: value })}
        hint='Сколько вы готовы внести в оплату заказа'
        error={ownFundsRub != null && !validAmount && product ? 'Сумма кредита должна быть от ' + formatMoney(product.minAmount) + ' до ' + formatMoney(product.maxAmount) : undefined} />
      <label className='order-field'>Срок кредита
        <select aria-label='Срок кредита' className='order-choice' value={termMonths} disabled={!product} onChange={(e) => update({ termMonths: Number(e.target.value) })}>
          {(product?.termOptions ?? [termMonths]).map((t) => <option value={t} key={t}>{formatMonths(t)}</option>)}
        </select>
      </label>
    </div>
    {products.isPending && <Loading text='Загружаем кредитные условия…' />}
    {(products.error || (products.data && !product)) && <div className='sc-stack'>
      <p role='alert'>Не удалось получить условия инвестиционного кредита.</p>
      <Button view='secondary' onClick={() => void products.refetch()}>Повторить загрузку условий</Button>
    </div>}
    {ownFundsRub != null && <Fact label='Потребуется в кредит'>{formatMoney(Math.max(0, amount))}</Fact>}
    {validAmount && validTerm && !ready && !quote.error && <Loading text='Рассчитываем платёж…' />}
    {quote.error && amount === stableAmount && validAmount && <div className='sc-stack'>
      <ErrorPlate error={quote.error} title='Расчёт временно недоступен' />
      <Button view='secondary' onClick={() => void quote.refetch()}>Повторить расчёт</Button>
    </div>}
    {ready && quote.data && <div className='sc-stack' aria-live='polite'>
      <div className='sc-facts'>
        <Fact label='Ориентировочный платёж в месяц'>{formatMoney(quote.data.monthlyPayment)}</Fact>
        <Fact label='Базовая ставка'>{quote.data.rate.toLocaleString('ru-RU')}% годовых</Fact>
        <Fact label='Переплата за срок'>{formatMoney(quote.data.overpayment)}</Fact>
      </div>
      <p className='sc-muted'>Точные сумму, ставку и график банк предложит после рассмотрения заявки.</p>
    </div>}
    <p>В SigmaBank будут переданы состав и цена заказа, ваш взнос и выбранный срок. Агент увидит общий этап заявки и получит от банка комиссию при заключении договора.</p>
    {user && user.role !== 'CLIENT' && <p>Сейчас открыт кабинет агента. Вход в качестве покупателя завершит этот сеанс в данной вкладке.</p>}
    {children({ ownFundsRub: ownFundsRub ?? 0, termMonths }, ready)}
  </div>;
}
