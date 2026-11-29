import { Fact, formatMoney, formatMonths, type InPersonDraftView, type ProductView } from '@smartcredit/shared';

import { orderMoney } from './purchaseOrder';

export function DraftDetails({ draft, product }: { draft: InPersonDraftView; product: ProductView | undefined }) {
  const purpose = product?.purposes.find(item => item.code === draft.purpose);
  return <>
    <div className='sc-facts'>
      {draft.purchaseOrder && <>
        <Fact label='Предмет заказа'>{draft.purchaseOrder.item}</Fact>
        <Fact label='Стоимость заказа'>{orderMoney(draft.purchaseOrder.price)}</Fact>
        <Fact label='Собственные средства'>{orderMoney(draft.purchaseOrder.ownContribution)}</Fact>
      </>}
      {product && <Fact label='Продукт'>{product.name}</Fact>}
      {draft.purpose === 'OTHER' ? <Fact label='Цель'>{draft.description}</Fact> : purpose && <Fact label='Цель'>{purpose.title}</Fact>}
      {draft.purchaseOrder
        ? <Fact label='Сумма финансирования'>{orderMoney(draft.amount)}</Fact>
        : <Fact label='Сумма'>{formatMoney(draft.amount)}</Fact>}
      <Fact label='Срок'>{formatMonths(draft.termMonths)}</Fact>
    </div>
    {draft.purpose !== 'OTHER' && draft.description && <p className='in-person-description'>{draft.description}</p>}
  </>;
}
