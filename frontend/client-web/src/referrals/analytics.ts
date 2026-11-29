import type { Referral } from './api';

export type DealFilter = 'ALL' | 'PAID' | 'ACTIVE' | 'ACTION_REQUIRED' | 'ACCRUED' | 'CLOSED';

const activeStages = new Set<Referral['stage']>(['DRAFT', 'IN_PROGRESS', 'ACTION_REQUIRED', 'APPROVED']);

export function isDirectOrderPayment(item: Pick<Referral, 'stage' | 'orderPaid'>) {
  return item.orderPaid && (item.stage === 'INVITED' || item.stage === 'EXPIRED');
}

export function matchesDealFilter(item: Referral | undefined, filter: DealFilter) {
  if (filter === 'ALL') return true;
  if (!item) return false;
  if (filter === 'PAID') return item.orderPaid;
  if (filter === 'ACTIVE') return activeStages.has(item.stage);
  if (filter === 'ACTION_REQUIRED') return item.stage === 'ACTION_REQUIRED';
  if (filter === 'ACCRUED') return item.rewardStatus === 'ACCRUED';
  return isDirectOrderPayment(item) || ['CLOSED', 'EXPIRED', 'SIGNED', 'ISSUED'].includes(item.stage);
}

export function summarizeReferrals(items: Referral[]) {
  const otherDeals = items.filter((item) => !isDirectOrderPayment(item));
  const count = (...stages: Referral['stage'][]) => otherDeals.filter((item) => stages.includes(item.stage)).length;
  const accrued = items.filter((item) => item.rewardStatus === 'ACCRUED');
  const amountsComplete = accrued.every((item) => item.rewardRub != null);
  // Суммируем в копейках, чтобы дробная комиссия не накапливала погрешность.
  const accruedRub = accrued.reduce((sum, item) => sum + Math.round((item.rewardRub ?? 0) * 100), 0) / 100;
  const contracts = count('SIGNED', 'ISSUED');
  return {
    total: items.length,
    paidOrders: items.filter((item) => item.orderPaid).length,
    active: items.filter((item) => activeStages.has(item.stage)).length,
    actionRequired: count('ACTION_REQUIRED'),
    contracts,
    accrued,
    accruedRub,
    amountsComplete,
    averageRewardRub: accrued.length && amountsComplete ? accruedRub / accrued.length : null,
    conversion: items.length ? contracts / items.length : null,
    distribution: [
      { label: 'Ожидают клиента', count: count('INVITED'), tone: 'neutral' },
      { label: 'Заполняют заявку', count: count('DRAFT'), tone: 'blue' },
      { label: 'На рассмотрении', count: count('IN_PROGRESS', 'ACTION_REQUIRED'), tone: 'amber' },
      { label: 'Ожидают подписания', count: count('APPROVED'), tone: 'blue' },
      { label: 'Договор заключён', count: contracts, tone: 'green' },
      { label: 'Оплачены без заявки', count: items.length - otherDeals.length, tone: 'green' },
      { label: 'Закрыты / срок истёк', count: count('CLOSED', 'EXPIRED'), tone: 'neutral' },
    ],
  };
}
