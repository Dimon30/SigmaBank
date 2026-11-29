import { formatMoney, parseKopecks, type InPersonDraftRequest } from '@smartcredit/shared';

export type MeetingRole = 'director' | 'purchaser';
export type PurchaseOrder = NonNullable<InPersonDraftRequest['purchaseOrder']>;
export interface OrderInput { item: string; price: string; ownContribution: string }

export const emptyOrder: OrderInput = { item: '', price: '', ownContribution: '0' };
export const orderMoney = (value: number) => formatMoney(value, 2);

export function orderAmounts(input: OrderInput) {
  const price = parseKopecks(input.price);
  const own = parseKopecks(input.ownContribution);
  const valid = price !== null && own !== null && own < price;
  return {
    price, own, financing: valid ? (price - own) / 100 : null,
  };
}

export function purchaseOrder(input: OrderInput, items: PurchaseOrder['items'] = []): PurchaseOrder | null {
  const { price, own, financing } = orderAmounts(input);
  const item = input.item.trim();
  if (!item || item.length > 300 || financing === null || own === null || price === null) return null;
  return { item, price: price / 100, ownContribution: own / 100, items };
}
