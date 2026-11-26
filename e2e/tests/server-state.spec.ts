import { expect, test, type Page } from '@playwright/test';

const CLIENT_URL = process.env.CLIENT_URL ?? 'http://localhost:3000';

async function applicationSnapshot(page: Page) {
  await page.goto(`${CLIENT_URL}/login`);
  const login = page.waitForResponse(response =>
    new URL(response.url()).pathname === '/api/v1/auth/demo-login' && response.request().method() === 'POST');
  await page.getByRole('button', { name: /Кофейня/ }).click();
  const { accessToken } = await (await login).json();
  const created = await page.request.post(`${CLIENT_URL}/api/v1/client/applications`, {
    headers: { Authorization: `Bearer ${accessToken}` },
    data: { productCode: 'EXPRESS', amount: 1_500_000, termMonths: 24, purpose: 'WORKING_CAPITAL' },
  });
  expect(created.ok()).toBeTruthy();
  return created.json();
}

test('форма ответа использует число подходящих документов из ответа сервера', async ({ page }) => {
  const app = await applicationSnapshot(page);
  app.details.identity.status = 'INFO_REQUESTED';
  app.details.lifecycle.canEdit = false;
  app.credit.review.infoRequest = {
    id: 1, question: 'Подтвердите выручку', requiredDocuments: [], state: 'OPEN', answer: null,
    fromSpecialist: true, createdAt: '2026-11-27T12:00:00Z',
    response: { open: true, attachedDocumentCount: 1, minAnswerLength: 2, maxAnswerLength: 2000 },
  };
  await page.route(`**/api/v1/client/applications/${app.details.identity.id}`, route => route.fulfill({
    contentType: 'application/json', body: JSON.stringify(app),
  }));
  await page.goto(`${CLIENT_URL}/applications/${app.details.identity.id}`);
  await expect(page.getByRole('textbox', { name: 'Комментарий (необязательно)', exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Отправить документы', exact: true })).toBeEnabled();
});

test('истёкшее предложение показывает запрет принятия от сервера', async ({ page }) => {
  const app = await applicationSnapshot(page);
  app.details.identity.status = 'APPROVED';
  app.details.lifecycle.canEdit = false;
  app.credit.offer = {
    id: 1, productCode: 'EXPRESS', productName: 'Экспресс-кредит', amount: 1_500_000, termMonths: 24,
    rate: 22.9, monthlyPayment: 78_000, totalPayment: 1_872_000, overpayment: 372_000,
    state: 'ACTIVE', expiresAt: '2020-01-01T00:00:00Z', changes: [],
    presentation: { isCounterOffer: false, canAccept: false, canDecline: true, canSign: false, expired: true },
  };
  await page.route(`**/api/v1/client/applications/${app.details.identity.id}`, route => route.fulfill({
    contentType: 'application/json', body: JSON.stringify(app),
  }));
  await page.goto(`${CLIENT_URL}/applications/${app.details.identity.id}`);
  await expect(page.getByText('Срок действия предложения истёк', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Принять предложение', exact: true })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Отказаться', exact: true })).toBeVisible();
});
