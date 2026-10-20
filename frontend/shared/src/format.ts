const money = new Intl.NumberFormat('ru-RU', {
  style: 'currency',
  currency: 'RUB',
  maximumFractionDigits: 0,
});

const dateTime = new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'long',
  hour: '2-digit',
  minute: '2-digit',
});

/** Сумма в рублях: 1 500 000 ₽ */
export const formatMoney = (rubles: number): string => money.format(rubles);

export const formatDateTime = (iso: string): string => dateTime.format(new Date(iso));
