import { Button } from '@alfalab/core-components-button';
import { useMutation } from '@tanstack/react-query';
import { requestId, ErrorPlate, formatMoney, Loading, useFormDraft, useAuth } from '@smartcredit/shared';
import { useRef } from 'react';
import { createOrder, useCatalog, type Catalog, type Selection } from './api';
import { OrderQuantity } from './OrderQuantity';
import './orders.css';

type Source = 'SHOP' | 'AGENT';
type CreatedOrder = Awaited<ReturnType<typeof createOrder>>;
type Props = { source: Source; onCreated: (created: CreatedOrder) => void };

export function OrderComposer(props: Props) {
  const catalog = useCatalog();
  if (catalog.isPending) return <Loading text='Загружаем комплектацию…' />;
  if (catalog.error || !catalog.data) return <div className='sc-stack'>
    <ErrorPlate error={catalog.error} title='Не удалось загрузить каталог' />
    <Button view='secondary' onClick={() => void catalog.refetch()}>Повторить загрузку</Button>
  </div>;
  return <Composition {...props} catalog={catalog.data} />;
}

function Composition({ source, onCreated, catalog }: Props & { catalog: Catalog }) {
  const { api, user } = useAuth();
  const defaults = Object.fromEntries(catalog.items.map(({ sku }) => [sku, source === 'AGENT' || sku === 'CNC_BASE' ? 1 : 0]));
  const { values: quantities, setValues: setQuantities, clear } = useFormDraft('order-cart:' + source, defaults);
  const pendingKey = useRef<{ cart: string; id: string } | null>(null);
  const storageKey = 'sigma:order-request:' + source + ':' + (user?.id ?? 'guest');
  const quantityOf = (sku: string) => quantities[sku] ?? (source === 'AGENT' || sku === 'CNC_BASE' ? 1 : 0);
  const selection: Selection = catalog.items.map(({ sku }) => ({ sku, quantity: quantityOf(sku) })).filter((i) => i.quantity > 0);
  const total = catalog.items.reduce((sum, i) => sum + i.unitPriceRub * quantityOf(i.sku), 0);
  const create = useMutation({
    mutationFn: ({ items, requestId }: { items: Selection; requestId: string }) => createOrder(api, source, items, requestId),
    onSuccess: (order) => {
      clear();
      pendingKey.current = null;
      try { sessionStorage.removeItem(storageKey); } catch { /* Хранилище вкладки может быть отключено. */ }
      onCreated(order);
    },
  });
  const submit = () => {
    const cart = JSON.stringify(selection);
    if (!pendingKey.current) {
      try { pendingKey.current = JSON.parse(sessionStorage.getItem(storageKey) ?? 'null'); } catch { /* Ключ сохранится в форме. */ }
    }
    if (pendingKey.current?.cart !== cart || !pendingKey.current.id) {
      pendingKey.current = { cart, id: requestId() };
      try { sessionStorage.setItem(storageKey, JSON.stringify(pendingKey.current)); } catch { /* Повтор в этой вкладке сохранит ключ. */ }
    }
    create.mutate({ items: selection, requestId: pendingKey.current.id });
  };

  return <div className='sc-stack order-section'>
    {source === 'SHOP' && <p>{catalog.merchantName}</p>}
    <ul className='order-items'>{catalog.items.map((item) => {
      const required = item.sku === 'CNC_BASE';
      const quantity = quantityOf(item.sku);
      return <li key={item.sku}><div><strong>{item.name}</strong>
        <small>{formatMoney(item.unitPriceRub)} за единицу</small></div>
        <OrderQuantity source={source} itemName={item.name} required={required} value={quantity}
          disabled={create.isPending} onChange={(next) => {
            setQuantities((current) => ({ ...current, [item.sku]: next }));
            create.reset();
          }} />
      </li>;
    })}</ul>
    <div className='order-total'><span>Стоимость комплекта</span><strong>{formatMoney(total)}</strong></div>
    {source === 'SHOP' && <p className='sc-muted'>В заказе можно выбрать оплату по счёту или рассчитать кредит для бизнеса.</p>}
    {create.error && <ErrorPlate error={create.error} title='Не удалось создать заказ. Попробуйте ещё раз' />}
    <div><Button view='accent' disabled={selection.length === 0} loading={create.isPending} onClick={submit}>
      {source === 'SHOP' ? 'Перейти к заказу' : 'Создать заказ для клиента'}
    </Button></div>
  </div>;
}
