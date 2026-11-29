import { Button } from '@alfalab/core-components-button';
import { useMutation } from '@tanstack/react-query';
import { ErrorPlate, formatMoney, Loading, useAuth, type ApiClient } from '@smartcredit/shared';
import { useLocation } from 'react-router';
import { useCatalog, type Catalog, type Selection } from './api';
import { OrderQuantity } from './OrderQuantity';
import { useShopSelection } from './useShopSelection';
import './orders.css';

type Source = 'SHOP' | 'AGENT';
type Props<T> = {
  source: Source;
  createOrder: (api: ApiClient, items: Selection, requestId: string) => Promise<T>;
  onCreated: (created: T) => void;
};

export function OrderComposer<T>(props: Props<T>) {
  const catalog = useCatalog();
  const location = useLocation();
  if (catalog.isPending) return <Loading text='Загружаем комплектацию…' />;
  if (catalog.error || !catalog.data) return <div className='sc-stack'>
    <ErrorPlate error={catalog.error} title='Не удалось загрузить каталог' />
    <Button view='secondary' onClick={() => void catalog.refetch()}>Повторить загрузку</Button>
  </div>;
  return <Composition key={props.source === 'SHOP' ? location.key : 'agent'} {...props} catalog={catalog.data} />;
}

function Composition<T>({ source, createOrder, onCreated, catalog }: Props<T> & { catalog: Catalog }) {
  const { api, user } = useAuth();
  const storageKey = 'sigma:order-request:' + source + ':' + (user?.id ?? 'guest');
  const { quantities, setQuantity, requestFor, complete } = useShopSelection(source === 'SHOP', storageKey);
  const quantityOf = (sku: string) => quantities[sku] ?? (source === 'AGENT' || sku === 'CNC_BASE' ? 1 : 0);
  const selection: Selection = catalog.items.map(({ sku }) => ({ sku, quantity: quantityOf(sku) })).filter((i) => i.quantity > 0);
  const total = catalog.items.reduce((sum, i) => sum + i.unitPriceRub * quantityOf(i.sku), 0);
  const create = useMutation({
    mutationFn: ({ items, requestId }: { items: Selection; requestId: string }) => createOrder(api, items, requestId),
    onSuccess: (order, { requestId }) => {
      complete(requestId);
      onCreated(order);
    },
  });
  const submit = () => {
    create.mutate({ items: selection, requestId: requestFor(JSON.stringify(selection)) });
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
            setQuantity(item.sku, next);
            create.reset();
          }} />
      </li>;
    })}</ul>
    <div className='order-total'><span>Стоимость комплекта</span><strong>{formatMoney(total)}</strong></div>
    {source === 'SHOP' && <p className='sc-muted'>В заказе можно выбрать оплату по счёту или рассчитать кредит для бизнеса.</p>}
    {create.error && <ErrorPlate error={create.error} title='Не удалось создать заказ. Попробуйте ещё раз' />}
    <div><Button view='accent' disabled={selection.length === 0} loading={create.isPending} onClick={submit}>
      {source === 'SHOP' ? 'Перейти к заказу' : 'Создать заказ'}
    </Button></div>
  </div>;
}
