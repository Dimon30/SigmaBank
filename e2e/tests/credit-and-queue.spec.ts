import { expect, test } from '@playwright/test';

const CLIENT_URL = process.env.CLIENT_URL ?? 'http://localhost:3000';
const BANK_URL = process.env.BANK_URL ?? 'http://localhost:3001';

for (const termMonths of [59, 72]) test(`разбор задачи сохраняет ${termMonths} месяцев а изменение условий требует нового подбора`, async ({ page }) => {
  await page.goto(`${CLIENT_URL}/login`);
  await page.getByRole('button', { name: /Профиль-М/ }).click();
  await page.getByRole('navigation', { name: 'Основная навигация' }).getByRole('link', { name: 'Подобрать кредит', exact: true }).click();
  await expect(page).toHaveTitle('Подобрать кредит — SigmaBank');
  await page.route('**/api/v1/client/assistant/parse', route => route.fulfill({
    contentType: 'application/json',
    body: JSON.stringify({ purpose: 'EQUIPMENT', purposeTitle: 'Купить оборудование или транспорт',
      amount: 20_000_000, termMonths, source: 'TEMPLATE' }),
  }));
  await page.getByRole('textbox', { name: 'Опишите задачу своими словами (необязательно)', exact: true }).fill('Купить станок');
  await page.getByRole('button', { name: 'Разобрать описание' }).click();
  await expect(page.getByRole('article').filter({ has: page.getByRole('heading', { name: 'Инвестиционный кредит', exact: true }) })).toBeVisible();
  await expect(page.getByRole('combobox')).toHaveText(new RegExp(`${termMonths} месяц`));
  await page.getByRole('textbox', { name: 'Сумма', exact: true }).fill('19000000');
  await expect(page.getByText('Условия изменились', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Оформить заявку', exact: true })).toHaveCount(0);
  await page.getByRole('button', { name: 'Подобрать', exact: true }).click();
  const offer = page.getByRole('article').filter({ has: page.getByRole('heading', { name: 'Инвестиционный кредит', exact: true }) });
  await offer.getByRole('button', { name: 'Оформить заявку', exact: true }).click();
  await expect(page.getByRole('heading', { name: /Заявка КЗ-/ })).toBeVisible();
  await expect(page.getByRole('textbox', { name: 'Сумма', exact: true })).toHaveValue(/19\s*000\s*000/);
  await expect(page).toHaveTitle('Заявка — SigmaBank');
});

test('вкладки очереди управляются стрелками Home и End с сохранением поиска', async ({ page }) => {
  await page.goto(`${BANK_URL}/login`);
  await page.getByRole('button', { name: /Аналитикова Мария Викторовна/ }).click();
  const review = page.getByRole('tab', { name: /Ждут решения/ });
  const all = page.getByRole('tab', { name: /^Все/ });
  await expect(review).toHaveAttribute('aria-selected', 'true');
  await page.getByRole('textbox', { name: 'Поиск: номер заявки, компания или ИНН', exact: true }).fill('Профиль');
  await review.press('End');
  await expect(all).toBeFocused();
  await expect(all).toHaveAttribute('aria-selected', 'true');
  await expect(page).toHaveURL(/group=ALL/);
  await all.press('ArrowRight');
  await expect(review).toBeFocused();
  await review.press('ArrowLeft');
  await expect(all).toBeFocused();
  await all.press('Home');
  await expect(review).toBeFocused();
  await expect(review).toHaveAttribute('aria-selected', 'true');
  await expect(page.getByRole('textbox', { name: 'Поиск: номер заявки, компания или ИНН', exact: true })).toHaveValue('Профиль');
});


test('очередь использует остаток SLA и общий счётчик от сервера', async ({ page }) => {
  await page.route('**/api/v1/bank/applications?*', route => route.fulfill({
    contentType: 'application/json',
    body: JSON.stringify({ total: 42, counts: { REVIEW: 1, PIPELINE: 0, CLIENT: 0, CLOSED: 0 }, items: [{
      id: '00000000-0000-4000-8000-000000000001', number: 'SLA-CLOCK-TEST', companyName: 'Тест SLA', inn: '0199100220',
      productName: 'Инвестиционный кредит', amount: 3000000, termMonths: 72, status: 'MANUAL_REVIEW',
      statusTitle: 'У специалиста', group: 'REVIEW', score: null, grade: null, recommendation: null, flags: [],
      assignee: null, submittedAt: '2020-01-01T00:00:00Z', updatedAt: '2020-01-01T00:00:00Z',
      slaDueAt: '2020-01-01T02:00:00Z', slaOverdue: false, slaRemainingMinutes: 120,
    }] }),
  }));
  await page.goto(`${BANK_URL}/login`);
  await page.getByRole('button', { name: /Аналитикова Мария Викторовна/ }).click();
  await expect(page.getByText('SLA: осталось 2 ч', { exact: true })).toBeVisible();
  await expect(page.getByRole('tab', { name: /^Все/ })).toContainText('42');
});
