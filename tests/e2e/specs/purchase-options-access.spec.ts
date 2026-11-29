import { expect, test } from '@playwright/test';

const url = process.env.CLIENT_URL ?? 'http://localhost:3000';
const id = '4bc27149-d8a5-4acf-b3ea-372fc76dd6d8';
const optionsPath = '/api/v1/client/applications/' + id + '/purchase-options';
const representative = { id: 'representative', login: 'representative', role: 'CLIENT',
  fullName: 'Ирина Лаврова', companyId: 'company', companyName: 'Учебная компания', email: null, position: null, phone: null };

test('второй представитель находит подбор компании и продолжает переписку с директором', async ({ page }) => {
  const messages = [{ id: 'director-question', role: 'USER', authorName: 'Директор компании',
    text: 'Для запуска нужна автоматическая подача.', createdAt: '2026-10-14T09:00:00Z', revision: '1', stale: false }];
  let version = 1;
  let selections = 0;
  await page.addInitScript(user => sessionStorage.setItem('sc-client-session', JSON.stringify({
    user, accessToken: 'test-token', expiresAt: '2099-01-01T00:00:00Z',
  })), representative);
  await page.route('**/api/v1/**', route => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (path.endsWith('/auth/me')) return route.fulfill({ json: representative });
    if (path.endsWith('/possible-applications')) return route.fulfill({ json: { authorityConfirmed: true, items: [] } });
    if (path === '/api/v1/client/purchase-options')
      return route.fulfill({ json: [{ applicationId: id, orderNumber: 'СЗ-000035' }] });
    if (path === optionsPath + '/selection') {
      selections++;
      return route.fulfill({ status: 404 });
    }
    if (path === optionsPath) return route.fulfill({ json: {
      available: true, revision: '1', offerAmountRub: 15_000_000, plannedOwnRub: 2_000_000,
      originalTotalRub: 22_000_000, selectedId: null, canSelect: false, historyAvailable: true, advice: null,
      options: [{ id: 'full', title: 'Полный комплект', reason: 'Автоподача сохранена', totalRub: 22_000_000,
        ownFundsRub: 7_000_000, extraOwnRub: 5_000_000, items: [{ sku: 'FEEDER', name: 'Модуль', quantity: 1, unitPriceRub: 5_000_000 }] }],
    } });
    if (path === optionsPath + '/conversation') {
      if (request.method() === 'POST') {
        const body = request.postDataJSON();
        expect(body).toMatchObject({ version, text: 'Директор подтвердил бюджет.' });
        expect(body.requestId).toBeTruthy();
        messages.push({ ...messages[0]!, id: 'representative-question', authorName: representative.fullName, text: body.text });
        version++;
      }
      return route.fulfill({ json: { messages, writable: true, version } });
    }
    return route.fulfill({ json: [] });
  });
  await page.goto(url + '/applications');
  await page.getByRole('link', { name: 'Заказ СЗ-000035' }).click();
  await expect(page.getByRole('heading', { name: 'Полный комплект' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Выбрать', exact: true })).toHaveCount(0);
  const chat = page.getByRole('button', { name: 'Подобрать с интеллектуальным помощником' });
  await chat.click();
  const history = page.getByRole('list', { name: 'История переписки' });
  await expect(history).toContainText('Директор компании');
  await page.getByRole('textbox', { name: 'Что важно сохранить в заказе?' }).fill('Директор подтвердил бюджет.');
  await page.getByRole('button', { name: 'Отправить сообщение' }).click();
  await expect(history).toContainText(representative.fullName);
  await page.reload();
  await chat.click();
  await expect(history).toContainText('Для запуска нужна автоматическая подача.');
  await expect(history).toContainText('Директор подтвердил бюджет.');
  expect(selections).toBe(0);
});
