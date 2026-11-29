import { expect, test } from '@playwright/test';

const url = process.env.CLIENT_URL ?? 'http://localhost:3000';
const app = '30000000-0000-4000-8000-000000000001';
const path = '/api/v1/client/applications/' + app + '/purchase-options';
const user = { id: 'director', login: 'director', role: 'CLIENT', fullName: 'Директор', companyId: 'company',
  companyName: 'Учебная компания', email: null, position: null, phone: null };
const option = { id: 'base', title: 'Станок с установкой', reason: 'В пределах взноса',
  items: [{ sku: 'CNC_BASE', name: 'Станок с установкой', quantity: 1, unitPriceRub: 17_000_000 }],
  totalRub: 17_000_000, ownFundsRub: 2_000_000, extraOwnRub: 0 };

test.beforeEach(async ({ page }) => {
  await page.addInitScript(user => sessionStorage.setItem('sc-client-session', JSON.stringify({
    user, accessToken: 'test-token', expiresAt: '2099-01-01T00:00:00Z',
  })), user);
});

test('изменившиеся условия требуют повторного выбора, отзыв доступа закрывает историю', async ({ page }) => {
  const preciseOption = { ...option, totalRub: 22_000_000.01, ownFundsRub: 2_000_000.02, extraOwnRub: 0.01,
    items: [{ ...option.items[0]!, unitPriceRub: 22_000_000.01 }] };
  let revision = 'first';
  let selected = false;
  let revoked = false;
  let attempts = 0;
  await page.route('**/api/v1/**', route => {
    const request = route.request();
    const address = new URL(request.url()).pathname;
    if (address.endsWith('/auth/me')) return route.fulfill({ json: user });
    if (revoked && address.startsWith(path)) return route.fulfill({ status: 404, json: { message: 'Заявка недоступна' } });
    if (address === path + '/selection') {
      attempts++;
      if (attempts === 1) {
        revision = 'second';
        return route.fulfill({ status: 409, json: { message: 'Условия изменились' } });
      }
      expect(request.postDataJSON()).toEqual({ revision, optionId: 'base' });
      expect(request.headers()['idempotency-key']).toBeTruthy();
      selected = true;
    }
    if (address === path || address === path + '/selection') return route.fulfill({ json: {
      available: true, canSelect: true, options: [preciseOption], offerAmountRub: 19_999_999.99, plannedOwnRub: 2_000_000.01,
      selectedId: selected ? 'base' : null, historyAvailable: true, revision,
    } });
    if (address === path + '/conversation') {
      if (request.method() === 'POST') { revoked = true; return route.fulfill({ status: 403 }); }
      return route.fulfill({ json: { version: 1, writable: true, messages: [
        { id: '1', role: 'USER', authorName: 'Представитель', text: 'Сохранить установку',
          revision, stale: false, createdAt: '2026-11-29T08:00:00Z' },
      ] } });
    }
    return route.fulfill({ status: 200, json: [] });
  });
  await page.goto(url + '/purchases/' + app + '/options');
  const choose = page.getByRole('button', { name: 'Выбрать', exact: true });
  const confirm = page.getByRole('button', { name: 'Подтвердить комплектацию' });
  await expect(page.getByText('Предложение банка · 19 999 999,99 ₽')).toBeVisible();
  const card = page.getByRole('article', { name: option.title });
  await expect(card).toContainText('22 000 000,01 ₽');
  await expect(card).toContainText('2 000 000,02 ₽');
  await expect(card).toContainText('Сверх запланированного взноса 0,01 ₽');
  await choose.click();
  await expect(page.getByRole('region', { name: 'Подтверждение комплектации' }))
    .toContainText('Итого 22 000 000,01 ₽ · собственные средства 2 000 000,02 ₽');
  await confirm.click();
  await expect(page.getByText('Не удалось подтвердить комплектацию')).toBeVisible();
  await expect(confirm).toHaveCount(0);
  await choose.click();
  await confirm.click();
  await expect(page.getByText('Выбранная комплектация')).toBeVisible();
  expect(attempts).toBe(2);
  await page.getByRole('button', { name: 'Подобрать с интеллектуальным помощником' }).click();
  const history = page.getByRole('list', { name: 'История переписки' });
  await expect(history).toContainText('Сохранить установку');
  await page.getByRole('textbox', { name: 'Что важно сохранить в заказе?' }).fill('Подобрать комплект');
  await page.getByRole('button', { name: 'Отправить сообщение' }).click();
  await expect(page.getByText('Не удалось получить комплектации')).toBeVisible();
  await expect(history).toHaveCount(0);
  await expect(page.getByRole('article')).toHaveCount(0);
});

test('чат ограничивает ввод и убирает прежние варианты, когда банк изменил условия', async ({ page }) => {
  let open = true;
  await page.setViewportSize({ width: 375, height: 812 });
  await page.route('**/api/v1/**', route => {
    const request = route.request();
    const address = new URL(request.url()).pathname;
    if (address.endsWith('/auth/me')) return route.fulfill({ json: user });
    if (address === path) return route.fulfill({ json: {
      available: open, historyAvailable: true, canSelect: open, selectedId: null, revision: open ? 'r1' : null,
      offerAmountRub: open ? 15_000_000 : null, options: open ? [option] : [],
    } });
    if (address === path + '/conversation') {
      if (request.method() === 'POST') {
        expect(request.postDataJSON().text).toHaveLength(1000);
        open = false;
        return route.fulfill({ status: 409, json: { code: 'PURCHASE_CHANGED', message: 'Условия заказа изменились' } });
      }
      return route.fulfill({ json: { version: 0, writable: open, messages: [] } });
    }
    return route.fulfill({ json: [] });
  });
  await page.goto(url + '/purchases/' + app + '/options');
  await page.getByRole('button', { name: 'Подобрать с интеллектуальным помощником' }).click();
  const input = page.getByRole('textbox', { name: 'Что важно сохранить в заказе?' });
  const send = page.getByRole('button', { name: 'Отправить сообщение' });
  await input.fill('   ');
  await expect(send).toBeDisabled();
  await input.fill('я'.repeat(1100));
  await expect(input).toHaveValue('я'.repeat(1000));
  await send.click();
  await expect(page.getByText('Переписка доступна для просмотра.')).toBeVisible();
  await expect(page.getByRole('article')).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Выбрать', exact: true })).toHaveCount(0);
});

test('карточки учитывают отправленное уточнение, даже если чат закрыли до ответа', async ({ page }) => {
  let replied = false;
  let finish!: () => void;
  const waiting = new Promise<void>(resolve => { finish = resolve; });
  const full = { ...option, id: 'full', title: 'Полный комплект' };
  await page.route('**/api/v1/**', async route => {
    const request = route.request();
    const address = new URL(request.url()).pathname;
    if (address.endsWith('/auth/me')) return route.fulfill({ json: user });
    if (address === path) return route.fulfill({ json: {
      available: true, canSelect: true, revision: 'r1', selectedId: null, historyAvailable: true,
      offerAmountRub: 15_000_000, plannedOwnRub: 2_000_000, options: replied ? [full] : [option, full],
    } });
    if (address === path + '/conversation') {
      if (request.method() === 'POST') {
        await waiting;
        replied = true;
      }
      return route.fulfill({ json: { version: replied ? 1 : 0, writable: true, messages: [] } });
    }
    return route.fulfill({ json: [] });
  });
  await page.goto(url + '/purchases/' + app + '/options');
  await expect(page.getByRole('article')).toHaveCount(2);
  await page.getByRole('button', { name: 'Подобрать с интеллектуальным помощником' }).click();
  await page.getByRole('textbox').fill('Сохраните полный комплект');
  await Promise.all([
    page.waitForRequest(request => request.method() === 'POST' && request.url().endsWith('/purchase-options/conversation')),
    page.getByRole('button', { name: 'Отправить сообщение' }).click(),
  ]);
  await page.getByRole('button', { name: 'Закрыть чат' }).click();
  finish();
  await expect(page.getByRole('article')).toHaveCount(1);
  await expect(page.getByRole('heading', { name: 'Полный комплект' })).toBeVisible();
});
