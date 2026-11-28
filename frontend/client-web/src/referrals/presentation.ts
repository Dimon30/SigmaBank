import type { Referral } from './api';

export const referralNumber = (id: string) => id.slice(0, 8).toUpperCase();

export const stages: Record<Referral['stage'], { title: string; next: string }> = {
  INVITED: { title: 'Приглашение создано', next: 'Агент передаёт ссылку. Клиент решает, начать ли заявку.' },
  EXPIRED: { title: 'Срок приглашения истёк', next: 'Агент может создать новое приглашение.' },
  DRAFT: { title: 'Клиент начал заявку', next: 'Клиент заполняет черновик и отправляет заявку.' },
  IN_PROGRESS: { title: 'Заявка на рассмотрении', next: 'Банк рассматривает заявку.' },
  ACTION_REQUIRED: { title: 'Требуется действие клиента', next: 'Клиент проверяет запрос банка в своём кабинете.' },
  APPROVED: { title: 'Условия одобрены', next: 'Клиент проверяет предложение и подписывает договор в своём кабинете.' },
  SIGNED: { title: 'Договор подписан', next: 'Банк оформляет выдачу средств.' },
  ISSUED: { title: 'Кредит выдан', next: 'Работа по приглашению завершена.' },
  CLOSED: { title: 'Заявка закрыта', next: 'Работа по приглашению завершена.' },
};
