import { expect, test } from '../fixtures';

const BANK_URL = process.env.BANK_URL ?? 'http://localhost:3001';

test('дашборд показывает сбой и восстанавливается при смене периода с реальными данными сервера', async ({ page }) => {
  test.setTimeout(45_000);
  const login = await page.request.post(`${BANK_URL}/api/v1/auth/demo-login`, { data: { login: 'head' } });
  expect(login.ok()).toBeTruthy();
  const session = await login.json();
  await page.goto(`${BANK_URL}/login`);
  await page.evaluate(value => sessionStorage.setItem('sc-bank-session', JSON.stringify(value)), session);
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Очередь заявок', exact: true })).toBeVisible();
  let unavailable = true;
  await page.route('**/api/v1/bank/dashboard?*', async route => {
    if (!unavailable) return route.continue();
    await route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ code: 'DASHBOARD_UNAVAILABLE', message: 'Дашборд временно недоступен' }) });
  });
  await page.getByRole('navigation', { name: 'Разделы' }).getByRole('link', { name: 'Дашборд', exact: true }).click();
  await expect(page.getByText('Дашборд временно недоступен', { exact: true })).toBeVisible();
  unavailable = false;
  for (const days of [7, 90]) {
    const response = page.waitForResponse(value => new URL(value.url()).pathname === '/api/v1/bank/dashboard' &&
      new URL(value.url()).searchParams.get('days') === String(days) && value.ok());
    await page.getByRole('button', { name: `${days} дн.`, exact: true }).click();
    const data = await (await response).json();
    await expect(page.getByText(new RegExp(`Активность за последние ${days} дн`))).toBeVisible();
    await expect(page.getByText('Заявок отправлено', { exact: true })).toBeVisible();
    await expect(page.getByText('Дашборд временно недоступен', { exact: true })).toBeHidden();
    expect(data.submitted).toBeGreaterThanOrEqual(0);
    expect(data.funnel.length).toBeGreaterThan(0);
  }
});
