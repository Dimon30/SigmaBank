const currency = new Intl.NumberFormat('ru-RU', {
  style: 'currency', currency: 'RUB', minimumFractionDigits: 0, maximumFractionDigits: 2,
});

export const displayAmount = (amount: number | null): string => amount == null ? '—' : currency.format(amount);

export function readAmount(text: string): number | null {
  const value = text.trim();
  if (!/^(?:\d+|\d{1,3}(?:\p{Zs}\d{3})+)(?:[.,]\d{1,2})?$/u.test(value)) return null;
  const amount = Number(value.replace(/\s/g, '').replace(',', '.'));
  return amount >= 1 && amount <= 500_000_000 ? amount : null;
}

export function readTerm(text: string): number | null {
  if (!/^\d+$/.test(text.trim())) return null;
  const months = Number(text);
  return months >= 1 && months <= 120 ? months : null;
}
