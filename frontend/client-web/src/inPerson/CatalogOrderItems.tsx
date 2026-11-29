import { Button } from '@alfalab/core-components-button';
import { ErrorPlate, Loading, formatMoney } from '@smartcredit/shared';
import { OrderQuantity } from '../orderCheckout/OrderQuantity';
import { type Catalog, type useCatalog } from '../orderCheckout/api';

export function catalogLines(catalog: Catalog | undefined, quantities: Record<string, number>) {
  return (catalog?.items ?? []).map(item => {
    const required = item.adjustmentRole ? item.adjustmentRole !== 'OPTIONAL' : item.sku === 'CNC_BASE';
    return { ...item, required, quantity: quantities[item.sku] ?? (required ? 1 : 0) };
  });
}

export function CatalogOrderItems({ catalog, lines, onChange }: {
  catalog: ReturnType<typeof useCatalog>; lines: ReturnType<typeof catalogLines>;
  onChange: (sku: string, quantity: number) => void;
}) {
  if (catalog.isPending) return <Loading text='Загружаем позиции каталога…' />;
  if (catalog.error) return <div className='sc-stack'>
    <ErrorPlate error={catalog.error} title='Не удалось загрузить каталог' />
    <Button type='button' view='secondary' onClick={() => void catalog.refetch()}>Повторить загрузку каталога</Button>
  </div>;
  return <ul aria-label='Позиции заказа' className='order-items'>{lines.map(line =>
    <li key={line.sku}><div><strong>{line.name}</strong><small>{formatMoney(line.unitPriceRub)} за единицу</small></div>
      <OrderQuantity source='AGENT' itemName={line.name} required={line.required} value={line.quantity}
        disabled={catalog.isFetching} onChange={quantity => onChange(line.sku, quantity)} />
    </li>)}</ul>;
}
