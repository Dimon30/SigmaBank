import { Button } from '@alfalab/core-components-button';
import { Fact, unwrap, useAuth } from '@smartcredit/shared';
import { useQuery } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { orderMoney } from './purchaseOrder';

export function PaymentEstimate({ code, amount, termMonths }: { code: string; amount: number; termMonths: number }) {
  const { api } = useAuth();
  const [stableAmount, setStableAmount] = useState<number | null>(null);
  useEffect(() => {
    const timer = window.setTimeout(() => setStableAmount(amount), 300);
    return () => window.clearTimeout(timer);
  }, [amount]);
  const current = amount === stableAmount;
  const quote = useQuery({
    queryKey: ['product-calculation', code, amount, termMonths], enabled: current,
    queryFn: ({ signal }) => unwrap(api.POST('/api/v1/products/{code}/calculation', {
      params: { path: { code } }, body: { amount, termMonths }, signal,
    })), staleTime: 60_000, retry: false,
  });
  if (!current || quote.isPending) return <p role='status'>Рассчитываем ориентировочный платёж…</p>;
  if (quote.isError) return <div className='sc-stack'>
    <p className='sc-error-message' role='status'>Расчёт платежа временно недоступен. Заказ можно сохранить.</p>
    <div><Button type='button' size={32} view='secondary' onClick={() => void quote.refetch()}>Повторить расчёт</Button></div>
  </div>;
  return <div aria-live='polite'>
    <Fact label={quote.data.repayment === 'INTEREST_ONLY' ? 'Ориентировочные проценты в месяц' : 'Ориентировочный платёж в месяц'}>{orderMoney(quote.data.monthlyPayment)}</Fact>
    <p className='sc-muted'>{quote.data.note}</p>
  </div>;
}
