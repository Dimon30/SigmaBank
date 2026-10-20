const money = new Intl.NumberFormat('ru-RU', { style: 'currency', currency: 'RUB', maximumFractionDigits: 0 });
const number = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 0 });
const date = new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'long', year: 'numeric' });
const dateTime = new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit' });

/** Сумма в рублях: 1 500 000 ₽ */
export const formatMoney = (rubles: number | null | undefined): string => (rubles == null ? '—' : money.format(rubles));

export const formatNumber = (value: number | null | undefined): string => (value == null ? '—' : number.format(value));

export const formatDate = (iso: string | null | undefined): string => (iso ? date.format(new Date(iso)) : '—');

export const formatDateTime = (iso: string | null | undefined): string => (iso ? dateTime.format(new Date(iso)) : '—');

/** Склонение: plural(5, ['месяц', 'месяца', 'месяцев']) → «месяцев» */
export function plural(n: number, forms: [string, string, string]): string {
  const mod10 = n % 10;
  const mod100 = n % 100;
  if (mod10 === 1 && mod100 !== 11) return forms[0];
  if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return forms[1];
  return forms[2];
}

export const formatMonths = (n: number | null | undefined): string =>
  n == null ? '—' : `${n} ${plural(n, ['месяц', 'месяца', 'месяцев'])}`;

/** Возраст бизнеса: «3 года 5 месяцев» */
export function formatAge(months: number | null | undefined): string {
  if (months == null) return '—';
  const years = Math.floor(months / 12);
  const rest = months % 12;
  const parts = [];
  if (years) parts.push(`${years} ${plural(years, ['год', 'года', 'лет'])}`);
  if (rest || !years) parts.push(`${rest} ${plural(rest, ['месяц', 'месяца', 'месяцев'])}`);
  return parts.join(' ');
}

/** Разбор суммы, введённой человеком: «1 500 000», «1,5 млн», «500 тыс». */
export function parseMoney(input: string): number | null {
  const s = input.toLowerCase().replace(/\s|₽|руб\.?/g, '').replace(',', '.');
  if (!s) return null;
  const m = s.match(/^(\d+(?:\.\d+)?)(млн|м|тыс|т|к)?$/);
  if (!m) return null;
  const base = parseFloat(m[1]);
  const mult = m[2]?.startsWith('м') ? 1_000_000 : m[2] ? 1_000 : 1;
  return Math.round(base * mult);
}

/** Виды залога — общие для мастера заявки и досье */
export const COLLATERAL_TITLES: Record<string, string> = {
  EQUIPMENT: 'Оборудование',
  VEHICLE: 'Транспорт',
  REAL_ESTATE: 'Недвижимость',
};

/** Размер файла: «820 КБ», «1,5 МБ» */
export const formatSize = (bytes: number): string =>
  bytes < 1024 * 1024
    ? `${Math.max(1, Math.round(bytes / 1024))} КБ`
    : `${(bytes / 1024 / 1024).toFixed(1).replace('.', ',')} МБ`;
