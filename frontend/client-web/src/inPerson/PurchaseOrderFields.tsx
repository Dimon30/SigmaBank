import { Input } from '@alfalab/core-components-input';
import { Fact, type ProductView } from '@smartcredit/shared';
import { orderAmounts, orderMoney, type OrderInput } from './purchaseOrder';

export function PurchaseOrderFields({ value, onChange, product, fromCatalog = false }: {
  value: OrderInput;
  onChange: (next: OrderInput) => void;
  product: ProductView | undefined;
  fromCatalog?: boolean;
}) {
  const { price, own, financing } = orderAmounts(value);
  const priceError = value.price && (price === null || price === 0) ? 'Введите стоимость больше нуля с точностью до копейки' : undefined;
  const ownError = own === null ? 'Укажите сумму с точностью до копейки или введите 0'
    : price !== null && price > 0 && own >= price ? 'Собственные средства должны быть меньше стоимости заказа' : undefined;
  return <>
    {!fromCatalog && <Input label='Предмет заказа' block maxLength={300} value={value.item}
      onChange={(_, { value: item }) => onChange({ ...value, item })} />}
    <div className='in-person-terms'>
      {fromCatalog ? <Fact label='Стоимость заказа'>{price === null ? '—' : orderMoney(price / 100)}</Fact> : <Input label='Стоимость заказа' block inputMode='decimal' rightAddons='₽' value={value.price} error={priceError}
        onChange={(_, { value: next }) => onChange({ ...value, price: next })} />}
      <Input label='Собственные средства' block inputMode='decimal' rightAddons='₽' value={value.ownContribution} error={ownError}
        onChange={(_, { value: next }) => onChange({ ...value, ownContribution: next })} />
    </div>
    <div aria-live='polite'>
      <Fact label='Сумма финансирования'>{financing === null ? '—' : orderMoney(financing)}</Fact>
      {financing !== null && product && (financing < product.minAmount || financing > product.maxAmount) &&
        <p role='status'>Для этого продукта сумма кредита должна быть от {orderMoney(product.minAmount)} до {orderMoney(product.maxAmount)}.</p>}
    </div>
  </>;
}
