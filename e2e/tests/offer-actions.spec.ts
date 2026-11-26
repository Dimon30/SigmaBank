import { apiPayload } from '../../frontend/shared/src/api/viewModels';
import { expect, test } from '@playwright/test';

const CLIENT_URL = process.env.CLIENT_URL ?? 'http://localhost:3000';

for (const reason of ['', 'rate']) {
  test(`отказ от предложения: отмена формы, ошибка и повтор ${reason ? 'с причиной' : 'без причины'}`, async ({ page }) => {
    await page.goto(`${CLIENT_URL}/login`);
    const login = page.waitForResponse(response => new URL(response.url()).pathname === '/api/v1/auth/demo-login');
    await page.getByRole('button', { name: /Профиль-М/ }).click();
    const { accessToken } = await (await login).json();
    const created = await page.request.post(`${CLIENT_URL}/api/v1/client/applications`, {
      headers: { Authorization: `Bearer ${accessToken}` },
      data: { productCode: 'INVESTMENT', amount: 20_000_000, termMonths: 60, purpose: 'EQUIPMENT' },
    });
    expect(created.ok()).toBeTruthy();
    const draft = apiPayload(await created.json());
    const offer = {
      id: 1, productCode: 'INVESTMENT', productName: 'Инвестиционный кредит', amount: 20_000_000,
      termMonths: 60, rate: 20, monthlyPayment: 530_000, totalPayment: 31_800_000, overpayment: 11_800_000,
      state: 'ACTIVE', expiresAt: '2030-01-01T00:00:00Z', changes: [],
      presentation: { isCounterOffer: false, canAccept: true, canDecline: true, canSign: false, expired: false },
    };
    const app = { ...draft, status: 'APPROVED', statusTitle: 'Одобрена', canEdit: false, canCancel: false, offer,
      decision: { outcome: 'APPROVED', message: 'Кредит одобрен', reasons: ['Кредит одобрен'], decidedAt: draft.createdAt } };
    const path = `/api/v1/client/applications/${draft.id}`;
    let current = app;
    await page.route(url => url.pathname === path, route => route.fulfill({ json: current }));
    let attempts = 0;
    await page.route(url => url.pathname === `${path}/offer/decline`, route => {
      attempts++;
      if (attempts === 1) return route.fulfill({ status: 503, json: { message: 'Повторите отказ позже' } });
      current = { ...app, status: 'DECLINED', statusTitle: 'Клиент отказался от предложения',
        offer: { ...offer, state: 'DECLINED', presentation: { ...offer.presentation, canAccept: false, canDecline: false } } };
      return route.fulfill({ json: current });
    });
    const reasons: unknown[] = [];
    await page.route(url => url.pathname === `/api/v1/client/analytics/applications/${draft.id}/events`, route => {
      const body = route.request().postDataJSON();
      if (body.type === 'OFFER_DECLINE_REASON') reasons.push(body.step);
      return route.fulfill({ status: 204 });
    });
    await page.goto(`${CLIENT_URL}/applications/${draft.id}`);
    await page.getByRole('button', { name: 'Отказаться', exact: true }).click();
    await page.getByLabel('Что не подошло?').selectOption(reason);
    await page.getByRole('button', { name: 'Вернуться', exact: true }).click();
    await expect(page.getByRole('button', { name: 'Закрыть заявку', exact: true })).toBeHidden();
    expect(attempts).toBe(0);
    await page.getByRole('button', { name: 'Отказаться', exact: true }).click();
    await expect(page.getByLabel('Что не подошло?')).toHaveValue(reason);
    await page.getByRole('button', { name: 'Закрыть заявку', exact: true }).click();
    await expect(page.getByText('Повторите отказ позже', { exact: true })).toBeVisible();
    expect(reasons).toEqual([]);
    await page.getByRole('button', { name: 'Закрыть заявку', exact: true }).click();
    await expect(page.getByRole('button', { name: 'Отказаться', exact: true })).toBeHidden();
    await expect(page.getByRole('button', { name: 'Принять предложение', exact: true })).toBeHidden();
    expect(attempts).toBe(2);
    if (reason) await expect.poll(() => reasons).toEqual([reason]);
    else expect(reasons).toEqual([]);
  });
}
