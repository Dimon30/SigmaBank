import { expect, test } from '../fixtures';

const client = process.env.CLIENT_URL ?? 'http://localhost:3000';
const bank = process.env.BANK_URL ?? 'http://localhost:3001';
const demoAccounts = '**/api/v1/auth/demo-accounts';
const loading = 'Загружаем список для быстрого входа…';

for (const [pageName, url, role] of [
  ['агент', client + '/sales/login', 'SALES_AGENT'],
  ['клиент', client + '/login', 'CLIENT'],
  ['банк', bank + '/login', 'UNDERWRITER'],
]) {
  test(`${pageName}: индикатор исчезает вместе с появлением кнопки быстрого входа`, async ({ page }) => {
    let showAccounts!: () => void;
    const pending = new Promise<void>((resolve) => { showAccounts = resolve; });
    let diagnosticCalls = 0;
    await page.route('**/api/v1/system/info', async (route) => {
      diagnosticCalls++;
      await route.abort();
    });
    await page.route(demoAccounts, async (route) => {
      await pending;
      await route.fulfill({ json: [{ login: 'test', role, fullName: 'Тестовый пользователь', position: null, companyName: null, scenario: null }] });
    });
    try {
      await page.goto(url);
      await expect(page.getByText(loading)).toBeVisible();
    } finally {
      showAccounts();
    }
    await expect(page.getByRole('button', { name: 'Тестовый пользователь' })).toBeEnabled();
    await expect(page.getByText(loading)).toBeHidden();
    expect(diagnosticCalls).toBe(0);
  });
}

test('банк: быстрый вход руководителя и аналитика учитывает доступ к полномочиям', async ({ page }) => {
  await page.goto(bank + '/login');
  const head = page.getByRole('button', { name: /Руководов Олег Павлович/ });
  const analyst = page.getByRole('button', { name: /Аналитикова Мария Викторовна/ });
  await expect(head).toContainText('Руководитель кредитования МСБ');
  await expect(analyst).toContainText('Кредитный аналитик');

  await head.click();
  const authorities = page.getByRole('link', { name: 'Полномочия', exact: true });
  const loaded = page.waitForResponse(response =>
    new URL(response.url()).pathname === '/api/v1/bank/company-authorities' && response.request().method() === 'GET');
  await authorities.click();
  expect((await loaded).status()).toBe(200);
  await expect(page.getByRole('heading', { name: 'Полномочия представителей' })).toBeVisible();

  await page.getByRole('button', { name: 'Выйти', exact: true }).click();
  await analyst.click();
  await expect(page.getByRole('heading', { name: 'Очередь заявок' })).toBeVisible();
  await expect(authorities).toHaveCount(0);
  await page.goto(bank + '/company-authorities');
  await expect(page).toHaveURL(bank + '/');
  await expect(page.getByRole('heading', { name: 'Очередь заявок' })).toBeVisible();
});

test('агент: после ошибки список можно загрузить заново, пустой список завершает загрузку', async ({ page }) => {
  let available = false;
  await page.route(demoAccounts, (route) => available
    ? route.fulfill({ json: [] })
    : route.fulfill({ status: 503, json: { message: 'Временно недоступно' } }));
  await page.goto(client + '/sales/login');
  await expect(page.getByText('Не удалось загрузить список для быстрого входа.')).toBeVisible();
  await expect(page.getByText(loading)).toBeHidden();
  await page.getByRole('textbox', { name: 'Логин', exact: true }).fill('test');
  available = true;
  const next = page.waitForResponse(demoAccounts);
  await page.getByRole('button', { name: 'Повторить загрузку' }).click();
  expect((await next).ok()).toBe(true);
  await expect(page.getByRole('status')).toBeHidden();
  await expect(page.getByRole('textbox', { name: 'Логин', exact: true })).toHaveValue('test');
});
