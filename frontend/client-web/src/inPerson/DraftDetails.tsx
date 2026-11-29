import { Fact, formatMoney, formatMonths, type InPersonDraftView, type ProductView } from '@smartcredit/shared';

import { orderMoney } from './purchaseOrder';

export function DraftDetails({ draft, product }: { draft: InPersonDraftView; product: ProductView | undefined }) {
  const purpose = product?.purposes.find(item => item.code === draft.purpose);
  return <>
    <div className='sc-facts'>
      {draft.purchaseOrder && <>
        <Fact label='Предмет заказа'>{draft.purchaseOrder.item}</Fact>
        {Boolean(draft.purchaseOrder.items?.length) && <ul aria-label='Согласованные позиции'>
          {(draft.purchaseOrder.items ?? []).map(line => <li key={line.sku}>{line.name} · {line.quantity} шт. × {orderMoney(line.unitPriceRub)}</li>)}
        </ul>}
        <Fact label={draft.status === 'ACCEPTED' ? 'Стоимость на встрече' : 'Стоимость заказа'}>{orderMoney(draft.purchaseOrder.price)}</Fact>
        <Fact label={draft.status === 'ACCEPTED' ? 'Взнос на встрече' : 'Собственные средства'}>{orderMoney(draft.purchaseOrder.ownContribution)}</Fact>
      </>}
      {product && <Fact label='Продукт'>{product.name}</Fact>}
      {purpose && <Fact label='Цель'>{purpose.title}</Fact>}
      {draft.purchaseOrder
        ? <Fact label='Сумма финансирования'>{orderMoney(draft.amount)}</Fact>
        : <Fact label='Сумма'>{formatMoney(draft.amount)}</Fact>}
      <Fact label='Срок'>{formatMonths(draft.termMonths)}</Fact>
    </div>
    {draft.description && <p className='in-person-description'>{draft.description}</p>}
  </>;
}
