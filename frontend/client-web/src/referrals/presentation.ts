import type { Referral } from './api';

const commissionMoney = new Intl.NumberFormat('ru-RU', {
  style: 'currency', currency: 'RUB', minimumFractionDigits: 0, maximumFractionDigits: 2,
});
const commissionPercent = new Intl.NumberFormat('ru-RU', { style: 'percent', maximumFractionDigits: 2 });

export const formatCommission = (amount: number) => commissionMoney.format(amount);

export function tariffText(terms: Pick<Referral, 'rewardRatePercent' | 'rewardCapRub'> & { rewardRub?: number | null }) {
  if (terms.rewardRatePercent != null && terms.rewardCapRub != null) {
    return `${commissionPercent.format(terms.rewardRatePercent / 100)} от суммы кредита по договору, максимум ${formatCommission(terms.rewardCapRub)}`;
  }
  return terms.rewardRub != null ? formatCommission(terms.rewardRub) : 'Условия недоступны';
}

export const referralNumber = (id: string) => id.slice(0, 8).toUpperCase();

export const stages: Record<Referral['stage'], { title: string; next: string }> = {
  INVITED: { title: 'Приглашение создано', next: 'Клиент может начать заявку по полученной ссылке.' },
  EXPIRED: { title: 'Срок приглашения истёк', next: 'Клиент может обратиться к агенту или оформить кредит в своём кабинете.' },
  DRAFT: { title: 'Клиент начал заявку', next: 'Клиент заполняет черновик и отправляет заявку.' },
  IN_PROGRESS: { title: 'Заявка на рассмотрении', next: 'Банк рассматривает заявку.' },
  ACTION_REQUIRED: { title: 'Требуется действие клиента', next: 'Клиент проверяет запрос банка в своём кабинете.' },
  APPROVED: { title: 'Условия одобрены', next: 'Клиент проверяет предложение и подписывает договор в своём кабинете.' },
  SIGNED: { title: 'Договор подписан', next: 'Банк оформляет выдачу средств.' },
  ISSUED: { title: 'Кредит выдан', next: 'Работа по приглашению завершена.' },
  CLOSED: { title: 'Заявка закрыта', next: 'Работа по приглашению завершена.' },
};
