import { isFiniteNumber } from './api/validation.ts';
const money = new Intl.NumberFormat('ru-RU', { style: 'currency', currency: 'RUB', maximumFractionDigits: 0 });
const number = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 0 });
const preciseMoney = new Intl.NumberFormat('ru-RU', { style: 'currency', currency: 'RUB', minimumFractionDigits: 0, maximumFractionDigits: 2 });
const preciseNumber = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 2 });
const date = new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'long', year: 'numeric' });
const dateTime = new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit' });

/** Russian mobile phone, including partial input and pasted numbers starting with 8. */
export function formatMobilePhone(value: string): string {
  let digits = value.replace(/\D/g, '');
  if (digits.startsWith('7') || digits.startsWith('8')) digits = digits.slice(1);
  digits = digits.slice(0, 10);
  if (!digits) return '+7';
  let result = '+7 (' + digits.slice(0, 3);
  if (digits.length >= 3) result += ')';
  if (digits.length > 3) result += ' ' + digits.slice(3, 6);
  if (digits.length > 6) result += '-' + digits.slice(6, 8);
  if (digits.length > 8) result += '-' + digits.slice(8, 10);
  return result;
}

/** Сумма в рублях: 1 500 000 ₽ */
export const formatMoney = (rubles: number | null | undefined, precision: 0 | 2 = 0): string =>
  isFiniteNumber(rubles) ? (precision === 2 ? preciseMoney : money).format(rubles) : '—';

export const formatNumber = (value: number | null | undefined, precision: 0 | 2 = 0): string =>
  isFiniteNumber(value) ? (precision === 2 ? preciseNumber : number).format(value) : '—';

export const formatDate = (iso: string | null | undefined): string => (iso && Number.isFinite(Date.parse(iso)) ? date.format(new Date(iso)) : '—');

export const formatDateTime = (iso: string | null | undefined): string => (iso && Number.isFinite(Date.parse(iso)) ? dateTime.format(new Date(iso)) : '—');

/** Склонение: plural(5, ['месяц', 'месяца', 'месяцев']) → «месяцев» */
export function plural(n: number, forms: readonly [string, string, string]): string {
  if (!Number.isSafeInteger(n)) return forms[2];
  const mod10 = n % 10;
  const mod100 = n % 100;
  if (mod10 === 1 && mod100 !== 11) return forms[0];
  if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return forms[1];
  return forms[2];
}

export const formatMonths = (n: number | null | undefined): string =>
  !isFiniteNumber(n) || !Number.isSafeInteger(n) || n < 0 ? '—' : `${n} ${plural(n, ['месяц', 'месяца', 'месяцев'])}`;

/** Возраст бизнеса: «3 года 5 месяцев» */
export function formatAge(months: number | null | undefined): string {
  if (!isFiniteNumber(months) || !Number.isSafeInteger(months) || months < 0) return '—';
  const years = Math.floor(months / 12);
  const rest = months % 12;
  const parts = [];
  if (years) parts.push(`${years} ${plural(years, ['год', 'года', 'лет'])}`);
  if (rest || !years) parts.push(`${rest} ${plural(rest, ['месяц', 'месяца', 'месяцев'])}`);
  return parts.join(' ');
}

function matchMoney(input: string) {
  const text = input.toLowerCase().replace(/\s|₽|руб\.?/g, '').replace(',', '.');
  return /^(\d+(?:\.\d+)?)(млн|м|тыс|т|к)?$/.exec(text);
}

/** Точный ввод с учётом разряда. Суммы с дробной копейкой не принимаются. */
export function parseKopecks(input: string): number | null {
  const match = matchMoney(input);
  if (!match?.[1]) return null;
  const [whole, fraction = ''] = match[1].split('.');
  const scale = match[2]?.startsWith('м') ? 8 : match[2] ? 5 : 2;
  if (fraction.length > scale) return null;
  const value = Number(whole + fraction.padEnd(scale, '0'));
  if (!Number.isSafeInteger(value) || Math.round((value / 100) * 100) !== value) return null;
  return value;
}

/** Разбор суммы, введённой человеком: «1 500 000», «1,5 млн», «500 тыс». */
export function parseMoney(input: string, precision: 0 | 2 = 0): number | null {
  if (precision === 2) {
    const kopecks = parseKopecks(input);
    return kopecks === null ? null : kopecks / 100;
  }
  const m = matchMoney(input);
  const base = m?.[1];
  if (base === undefined) return null;
  const suffix = m?.[2];
  const mult = suffix?.startsWith('м') ? 1_000_000 : suffix ? 1_000 : 1;
  const result = Math.round(Number(base) * mult);
  return Number.isSafeInteger(result) ? result : null;
}

/** Виды залога — общие для мастера заявки и досье */
export const COLLATERAL_TITLES = {
  EQUIPMENT: 'Оборудование',
  VEHICLE: 'Транспорт',
  REAL_ESTATE: 'Недвижимость',
} as const;

/** Размер файла: «820 КБ», «1,5 МБ» */
export const formatSize = (bytes: number): string =>
  !isFiniteNumber(bytes) || bytes < 0 ? '—' : bytes < 1024 * 1024
    ? `${Math.max(1, Math.round(bytes / 1024))} КБ`
    : `${(bytes / 1024 / 1024).toFixed(1).replace('.', ',')} МБ`;
