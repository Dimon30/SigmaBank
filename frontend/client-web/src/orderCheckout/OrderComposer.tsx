import { Button } from '@alfalab/core-components-button';
import { useMutation } from '@tanstack/react-query';
import { ErrorPlate, formatMoney, useAuth } from '@smartcredit/shared';
import { createShopOrder, type Catalog, type Selection } from './api';
import { OrderQuantity } from './OrderQuantity';
import { useShopSelection } from './useShopSelection';
import './orders.css';

export function OrderComposer({ catalog, onCreated }: { catalog: Catalog; onCreated: (token: string) => void }) {
  const { api, user } = useAuth();
  const storageKey = 'sigma:order-request:SHOP:' + (user?.id ?? 'guest');
  const defaults = Object.fromEntries(catalog.items.map(({ sku }) => [sku, sku === 'CNC_BASE' ? 1 : 0]));
  const { quantities, setQuantity, requestFor, complete } = useShopSelection(storageKey, defaults);
  const quantityOf = (sku: string) => quantities[sku] ?? (sku === 'CNC_BASE' ? 1 : 0);
  const selection: Selection = catalog.items.map(({ sku }) => ({ sku, quantity: quantityOf(sku) })).filter((i) => i.quantity > 0);
  const total = catalog.items.reduce((sum, i) => sum + i.unitPriceRub * quantityOf(i.sku), 0);
  const create = useMutation({
    mutationFn: ({ items, requestId }: { items: Selection; requestId: string }) => createShopOrder(api, items, requestId),
    onSuccess: ({ token }, { requestId }) => {
      complete(requestId);
      onCreated(token);
    },
  });
  const submit = () => {
    create.mutate({ items: selection, requestId: requestFor(JSON.stringify(selection)) });
  };

  return <div className='sc-stack order-section'>
    <p>{catalog.merchantName}</p>
    <ul className='order-items'>{catalog.items.map((item) => {
      const required = item.sku === 'CNC_BASE';
      const quantity = quantityOf(item.sku);
      return <li key={item.sku}><div><strong>{item.name}</strong>
        <small>{formatMoney(item.unitPriceRub)} за единицу</small></div>
        <OrderQuantity itemName={item.name} required={required} value={quantity}
          disabled={create.isPending} onChange={(next) => {
            setQuantity(item.sku, next);
            create.reset();
          }} />
      </li>;
    })}</ul>
    <div className='order-total'><span>Стоимость комплекта</span><strong>{formatMoney(total)}</strong></div>
    <p className='sc-muted'>В заказе можно выбрать оплату по счёту или рассчитать кредит для бизнеса.</p>
    {create.error && <ErrorPlate error={create.error} title='Не удалось создать заказ. Попробуйте ещё раз' />}
    <div><Button view='accent' disabled={selection.length === 0} loading={create.isPending} onClick={submit}>
      Перейти к заказу
    </Button></div>
  </div>;
}
