import test from 'node:test';
import assert from 'node:assert/strict';
import { parseMoney, formatMobilePhone, formatAge, formatMonths, formatMoney, formatNumber, formatDate, formatDateTime, formatSize, plural } from '../../frontend/shared/src/format.ts';

test('financial input accepts supported amounts and rejects incomplete or negative data', () => {
  for (const [input, value] of [['1 500 000 ₽', 1500000], ['1,5 млн', 1500000], ['2м', 2000000], ['500 тыс', 500000], ['3т', 3000], ['3к', 3000], ['0', 0], ['1.49', 1], ['1.5 руб.', 2]]) {
    assert.equal(parseMoney(input), value, input);
  }
  for (const input of ['', ' ', '-5', '1,2,3', 'деньги', '1e6', '1.']) assert.equal(parseMoney(input), null, input);
});

test('presentation preserves missing versus zero amounts and all Russian plural boundaries', () => {
  for (const absent of [undefined, null]) {
    for (const format of [formatAge, formatMonths, formatMoney, formatNumber, formatDate, formatDateTime]) assert.equal(format(absent), '—');
  }
  assert.equal(formatNumber(0), '0');
  assert.match(formatMoney(0), /0\s₽/);
  for (const [n, ending] of [[0, 'месяцев'], [1, 'месяц'], [2, 'месяца'], [4, 'месяца'], [5, 'месяцев'], [11, 'месяцев'], [12, 'месяцев'], [14, 'месяцев'], [21, 'месяц'], [22, 'месяца']]) {
    assert.equal(plural(n, ['месяц', 'месяца', 'месяцев']), ending);
    assert.equal(formatMonths(n), `${n} ${ending}`);
  }
});

test('age, file sizes and dates handle displayed boundaries', () => {
  assert.equal(formatAge(0), '0 месяцев');
  assert.equal(formatAge(12), '1 год');
  assert.equal(formatAge(29), '2 года 5 месяцев');
  assert.equal(formatAge(60), '5 лет');
  assert.equal(formatSize(0), '1 КБ');
  assert.equal(formatSize(1024), '1 КБ');
  assert.equal(formatSize(1024 * 1024), '1,0 МБ');
  assert.equal(formatSize(1.5 * 1024 * 1024), '1,5 МБ');
  assert.match(formatDate('2026-11-28T12:00:00Z'), /28 ноября 2026/);
  assert.match(formatDateTime('2026-11-28T12:00:00Z'), /28 ноября/);
});


test('mobile phone formatting accepts typing and pasted Russian phone numbers', () => {
  for (const input of ['9002533443', '+79002533443', '8 (900) 253-34-43', '+7 (900) 253-34-43']) {
    assert.equal(formatMobilePhone(input), '+7 (900) 253-34-43');
  }
  for (const [input, expected] of [['', '+7'], ['+7', '+7'], ['+79', '+7 (9'], ['+7900', '+7 (900)'], ['+79002', '+7 (900) 2'], ['+79002533', '+7 (900) 253-3']]) {
    assert.equal(formatMobilePhone(input), expected);
    assert.equal(formatMobilePhone(expected), expected);
  }
  assert.equal(formatMobilePhone('+79002533443999'), '+7 (900) 253-34-43');
});
