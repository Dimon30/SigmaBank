import { randomInt } from 'node:crypto';
import { expect, type APIRequestContext, type Page } from '@playwright/test';
import { fileURLToPath } from 'node:url';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
const passportSample = fileURLToPath(new URL('../../api/fixtures/passport-sample.png', import.meta.url));

async function unusedCompanyInn(request: APIRequestContext) {
  const weights = [2, 4, 10, 3, 5, 9, 4, 6, 8];
  for (let attempt = 0; attempt < 10; attempt++) {
    const digits = '0199' + String(randomInt(100_000)).padStart(5, '0');
    const checksum = weights.reduce((sum, weight, index) => sum + Number(digits[index]) * weight, 0) % 11 % 10;
    const inn = digits + checksum;
    const response = await request.get(clientUrl + '/api/v1/auth/registration/company', { params: { inn } });
    expect(response.ok()).toBeTruthy();
    const company = await response.json();
    if (company.active && !company.alreadyRegistered) return inn;
  }
  throw new Error('Не найден свободный активный тестовый ИНН с префиксом 0199');
}

export async function registerTestCompany(client: Page, request: APIRequestContext) {
  const inn = await unusedCompanyInn(request);
  await client.getByLabel('ИНН организации или ИП', { exact: true }).fill(inn);
  await client.getByRole('button', { name: 'Найти', exact: true }).click();
  await client.getByLabel('Мобильный телефон', { exact: true }).fill('+7 912 345-67-89');
  await client.getByLabel('Email', { exact: true }).fill('demo.' + inn + '@example.com');
  await client.getByLabel('Логин', { exact: true }).fill('demo.' + inn);
  await client.getByLabel('Пароль', { exact: true }).fill('DemoRef2026');
  await client.getByLabel('Повторите пароль', { exact: true }).fill('DemoRef2026');
  await client.getByText(/^Даю согласие на обработку персональных данных/).click();
  await client.getByText('Подтверждаю, что вправе действовать от имени компании').click();
  const passportPages = client.locator('input[type="file"]');
  await passportPages.nth(0).setInputFiles(passportSample);
  await passportPages.nth(1).setInputFiles(passportSample);
  await client.getByRole('button', { name: 'Отправить заявку на проверку', exact: true }).click();

  await expect(client).toHaveURL(/\/registration\/pending/);
  const tracking = await client.evaluate(() => JSON.parse(sessionStorage.getItem('sc-registration-tracking') ?? 'null')) as { id: string } | null;
  expect(tracking?.id).toBeTruthy();
  const reviewerLogin = await request.post(clientUrl + '/api/v1/auth/demo-login', { data: { login: 'analyst' } });
  expect(reviewerLogin.ok()).toBeTruthy();
  const reviewer = await reviewerLogin.json() as { accessToken: string };
  const decision = await request.post(clientUrl + `/api/v1/bank/registration-requests/${tracking!.id}/decision`, {
    headers: { Authorization: `Bearer ${reviewer.accessToken}` },
    data: { approved: true, rejectionMessage: null },
  });
  expect(decision.status()).toBe(204);

  const loginPath = new URL(client.url()).searchParams.get('returnTo') ?? '/login';
  await expect(client.getByRole('heading', { name: 'Заявка одобрена', exact: true })).toBeVisible({ timeout: 15_000 });
  await client.getByRole('link', { name: 'Перейти ко входу', exact: true }).click();
  await client.getByLabel('Логин', { exact: true }).fill('demo.' + inn);
  await client.getByLabel('Пароль', { exact: true }).fill('DemoRef2026');
  await client.getByRole('button', { name: 'Войти', exact: true }).click();
  const expected = new URL(loginPath, clientUrl);
  await expect(client).toHaveURL(url => url.pathname === expected.pathname && url.search === expected.search);
}
