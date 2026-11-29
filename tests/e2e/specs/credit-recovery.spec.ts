import { expect, test } from '../fixtures';

const CLIENT_URL = process.env.CLIENT_URL ?? 'http://localhost:3000';

test('клиент указывает свою цель при подборе и видит её в созданной заявке', async ({ page }) => {
  await page.goto(CLIENT_URL + '/login');
  await page.getByRole('button', { name: /Кофейня/ }).click();
  await page.getByRole('navigation', { name: 'Основная навигация' }).getByRole('link', { name: 'Подобрать кредит' }).click();
  await page.getByRole('button', { name: /^Другое/ }).click();
  const description = page.getByRole('textbox', { name: 'Укажите свою цель кредита' });
  const search = page.getByRole('button', { name: 'Подобрать', exact: true });
  await description.fill('   ');
  await expect(search).toBeDisabled();
  const goal = 'Создание лаборатории контроля качества';
  await description.fill('  ' + goal + '  ');
  await search.click();
  const offer = page.getByRole('button', { name: 'Оформить заявку', exact: true }).first();
  const created = page.waitForRequest(request => request.method() === 'POST' &&
    new URL(request.url()).pathname === '/api/v1/client/applications');
  await offer.click();
  expect((await created).postDataJSON()).toMatchObject({ purpose: 'OTHER', purposeDescription: goal });
  await expect(page.getByRole('heading', { name: /Заявка КЗ-/ })).toBeVisible();
  await expect(description).toHaveValue(goal);
});

test('подбор заявки восстанавливается после сбоев API и безопасно повторяет создание черновика', async ({ page }) => {
  let purposesRequests = 0;
  let inputOptionsRequests = 0;
  let recommendationRequests = 0;
  const createKeys: string[] = [];
  const createdIds: string[] = [];

  await page.route('**/api/v1/products/purposes', async (route) => {
    purposesRequests++;
    if (purposesRequests <= 2) {
      await route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ message: 'Тестовый сбой целей' }) });
      return;
    }
    await route.continue();
  });
  await page.route('**/api/v1/products/input-options', async (route) => {
    inputOptionsRequests++;
    if (inputOptionsRequests <= 2) {
      await route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ message: 'Тестовый сбой ограничений' }) });
      return;
    }
    await route.continue();
  });
  await page.route('**/api/v1/products/recommendations', async (route) => {
    recommendationRequests++;
    if (recommendationRequests === 1) {
      await route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ message: 'Тестовый сбой подбора' }) });
      return;
    }
    await route.continue();
  });
  await page.route('**/api/v1/client/applications', async (route) => {
    if (route.request().method() !== 'POST') {
      await route.continue();
      return;
    }
    createKeys.push(route.request().headers()['idempotency-key'] ?? '');
    const response = await route.fetch();
    const body = await response.body();
    const app = JSON.parse(body.toString()) as { id: string };
    createdIds.push(app.id);
    if (createKeys.length === 1) {
      // Сервер уже создал заявку, но ответ потерялся на пути к браузеру.
      await route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ message: 'Тестовый обрыв ответа' }) });
      return;
    }
    await route.fulfill({ status: response.status(), contentType: 'application/json', body: body.toString() });
  });

  await page.goto(`${CLIENT_URL}/login`);
  await page.getByRole('button', { name: /Кофейня/ }).click();
  await page.getByRole('navigation', { name: 'Основная навигация' }).getByRole('link', { name: 'Подобрать кредит' }).click();

  // Две автоматические попытки исчерпаны; ручное восстановление каждого справочника должно сработать.
  await page.getByRole('button', { name: 'Повторить загрузку целей' }).waitFor();
  await page.getByRole('button', { name: 'Повторить загрузку условий' }).waitFor();
  await page.getByRole('button', { name: 'Повторить загрузку целей' }).click();
  await page.getByRole('button', { name: 'Повторить загрузку условий' }).click();
  const purpose = page.getByRole('button', { name: 'Пополнить оборотные средства' });
  await expect(purpose).toBeVisible();
  await purpose.click();
  await page.getByRole('textbox', { name: 'Сумма', exact: true }).fill('2000000');
  await page.getByRole('combobox').click();
  await page.getByRole('option', { name: '36 месяцев', exact: true }).click();
  await expect(page.getByRole('combobox')).toContainText('36 месяцев');
  const storedSelection = await page.evaluate(() => Object.entries(sessionStorage).find(([key]) => key.endsWith(':credit-selection'))?.[1]);
  expect(JSON.parse(storedSelection ?? '{}').data?.term).toBe(36);

  // После перезагрузки страницы введённые параметры не теряются.
  await page.reload();
  await expect(page.getByRole('button', { name: 'Пополнить оборотные средства' })).toHaveAttribute('aria-pressed', 'true');
  await expect(page.getByRole('textbox', { name: 'Сумма', exact: true })).toHaveValue(/2\s*000\s*000/);
  await expect(page.getByRole('combobox')).toContainText('36 месяцев');

  await page.getByRole('button', { name: 'Подобрать', exact: true }).click();
  await page.getByRole('button', { name: 'Повторить подбор' }).waitFor();
  await page.getByRole('button', { name: 'Повторить подбор' }).click();
  await expect(page.getByRole('heading', { name: '3. Подходящие продукты' })).toBeVisible();

  const offer = page.getByRole('article').filter({ has: page.getByRole('button', { name: 'Оформить заявку', exact: true }) }).first();
  await offer.getByRole('button', { name: 'Оформить заявку', exact: true }).click();
  await page.getByRole('button', { name: 'Повторить создание заявки' }).waitFor();
  await page.getByRole('button', { name: 'Повторить создание заявки' }).click();

  await expect(page).toHaveURL(/\/applications\/[0-9a-f-]+$/i);
  await expect(page.getByRole('heading', { name: /Заявка КЗ-/ })).toBeVisible();
  expect(purposesRequests).toBeGreaterThanOrEqual(3);
  expect(inputOptionsRequests).toBeGreaterThanOrEqual(3);
  expect(recommendationRequests).toBeGreaterThanOrEqual(2);
  expect(createKeys).toHaveLength(2);
  expect(createKeys[0]).toBeTruthy();
  expect(createKeys[1]).toBe(createKeys[0]);
  expect(createdIds[1]).toBe(createdIds[0]);
});
