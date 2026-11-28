import { Fact, formatMoney, formatMonths, type InPersonDraftView, type ProductView } from '@smartcredit/shared';

export function DraftDetails({ draft, product }: { draft: InPersonDraftView; product: ProductView | undefined }) {
  const purpose = product?.purposes.find(item => item.code === draft.purpose);
  return <>
    <div className='sc-facts'>
      {product && <Fact label='Продукт'>{product.name}</Fact>}
      {purpose && <Fact label='Цель'>{purpose.title}</Fact>}
      <Fact label='Сумма'>{formatMoney(draft.amount)}</Fact>
      <Fact label='Срок'>{formatMonths(draft.termMonths)}</Fact>
    </div>
    {draft.description && <p className='in-person-description'>{draft.description}</p>}
  </>;
}
