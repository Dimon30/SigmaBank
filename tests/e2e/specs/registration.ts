import { randomInt } from 'node:crypto';
import { expect, type APIRequestContext, type Page } from '@playwright/test';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
const bankUrl = process.env.BANK_URL ?? 'http://localhost:3001';

export async function unusedCompanyInn(request: APIRequestContext) {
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

async function uploadTestPage(client: Page, pageNumber: 2 | 3) {
  const encoded = await client.evaluate(number => {
    const canvas = document.createElement('canvas');
    canvas.width = 320;
    canvas.height = 256;
    const context = canvas.getContext('2d')!;
    context.fillStyle = 'white';
    context.fillRect(0, 0, canvas.width, canvas.height);
    context.fillStyle = 'black';
    context.font = '24px sans-serif';
    context.fillText('Synthetic test page ' + number, 20, 80);
    return canvas.toDataURL('image/png').split(',')[1];
  }, pageNumber);
  await client.getByLabel('Страница ' + pageNumber, { exact: true }).setInputFiles({
    name: 'test-page-' + pageNumber + '.png', mimeType: 'image/png', buffer: Buffer.from(encoded, 'base64'),
  });
}

async function approveRegistration(client: Page, inn: string) {
  const browser = client.context().browser();
  if (!browser) throw new Error('Для проверки регистрации нужен отдельный браузерный контекст банка');
  const reviewer = await browser.newPage();
  try {
    await reviewer.goto(bankUrl + '/login');
    await reviewer.getByRole('button', { name: /Аналитикова Мария Викторовна/ }).click();
    await reviewer.getByRole('link', { name: 'Проверка регистрации', exact: true }).click();
    const queue = reviewer.locator('.sc-registration-review__list');
    const innWithDate = reviewer.locator('small').filter({ hasText: new RegExp('^' + inn + ' · ') });
    await queue.getByRole('button').filter({ has: innWithDate }).click();
    await expect(reviewer.locator('.sc-facts').getByText(inn, { exact: true })).toBeVisible();
    const review = reviewer.getByRole('img', { name: 'Вторая страница паспорта' });
    await expect(review).toBeVisible();
    await expect(reviewer.getByRole('img', { name: 'Третья страница паспорта' })).toBeVisible();
    const decision = reviewer.waitForResponse(r => r.request().method() === 'POST' &&
      /\/bank\/registration-requests\/[^/]+\/decision$/.test(new URL(r.url()).pathname));
    await reviewer.getByRole('button', { name: 'Одобрить заявку', exact: true }).click();
    expect((await decision).ok()).toBeTruthy();
  } finally {
    await reviewer.close();
  }
}

export async function registerTestCompany(client: Page, request: APIRequestContext, companyInn?: string) {
  const inn = companyInn ?? await unusedCompanyInn(request);
  const login = 'demo.' + inn;
  const password = 'DemoRef2026';
  await client.getByLabel('ИНН организации или ИП', { exact: true }).fill(inn);
  await client.getByRole('button', { name: 'Найти', exact: true }).click();
  await client.getByLabel('Мобильный телефон', { exact: true }).fill('+7 912 345-67-89');
  await client.getByLabel('Email', { exact: true }).fill('demo.' + inn + '@example.com');
  await client.getByLabel('Логин', { exact: true }).fill(login);
  await client.getByLabel('Пароль', { exact: true }).fill(password);
  await client.getByLabel('Повторите пароль', { exact: true }).fill(password);
  await uploadTestPage(client, 2);
  await uploadTestPage(client, 3);
  await client.getByText(/^Даю согласие на обработку персональных данных/).click();
  await client.getByText('Подтверждаю, что вправе действовать от имени компании').click();
  await client.getByRole('button', { name: 'Отправить заявку на проверку', exact: true }).click();
  await expect(client).toHaveURL(clientUrl + '/registration/pending');
  await expect(client.getByText('Проверяем данные', { exact: true })).toBeVisible();
  await approveRegistration(client, inn);
  await client.reload();
  await client.getByRole('button', { name: 'Перейти ко входу', exact: true }).click();
  await client.getByLabel('Логин', { exact: true }).fill(login);
  await client.getByLabel('Пароль', { exact: true }).fill(password);
  await client.getByRole('button', { name: 'Войти', exact: true }).click();
}
