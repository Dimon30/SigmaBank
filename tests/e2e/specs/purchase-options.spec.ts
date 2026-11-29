import { expect, test } from '@playwright/test';

const url = process.env.CLIENT_URL ?? 'http://localhost:3000';
const app = '30000000-0000-4000-8000-000000000001';
const path = '/api/v1/client/applications/' + app + '/purchase-options';
const user = { id: 'director', login: 'director', role: 'CLIENT', fullName: 'Директор', companyId: 'company',
  companyName: 'Учебная компания', email: null, position: null, phone: null };
const option = { id: 'base', title: 'Станок с установкой', reason: 'В пределах взноса',
  items: [{ sku: 'CNC_BASE', name: 'Станок с установкой', quantity: 1, unitPriceRub: 17_000_000 }],
  totalRub: 17_000_000, ownFundsRub: 2_000_000, extraOwnRub: 0 };

test('изменившиеся условия требуют повторного выбора, отзыв доступа закрывает историю', async ({ page }) => {
  let revision = 'first';
  let selected = false;
  let revoked = false;
  let attempts = 0;
  await page.addInitScript(user => sessionStorage.setItem('sc-client-session', JSON.stringify({
    user, accessToken: 'test-token', expiresAt: '2099-01-01T00:00:00Z',
  })), user);
  await page.route('**/api/v1/**', route => {
    const request = route.request();
    const address = new URL(request.url()).pathname;
    if (address.endsWith('/auth/me')) return route.fulfill({ json: user });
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
      available: true, canSelect: true, options: [option], offerAmountRub: 15_000_000, plannedOwnRub: 2_000_000,
      selectedId: selected ? 'base' : null, historyAvailable: true, revision,
    } });
    if (address === path + '/conversation') {
      if (revoked) return route.fulfill({ status: 404, json: { message: 'Заявка недоступна' } });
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
  await choose.click();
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
  await expect(page.getByText('Не удалось открыть переписку')).toBeVisible();
  await expect(history).toHaveCount(0);
});
