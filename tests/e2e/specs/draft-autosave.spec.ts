import { apiPayload } from '../../../frontend/shared/src/api/viewModels';
import { expect, test, type Page } from '../fixtures';

const CLIENT_URL = process.env.CLIENT_URL ?? 'http://localhost:3000';

const field = (page: Page, label: string) => page.getByRole('textbox', { name: label, exact: true });

test('черновик сохраняет неудачный патч вместе со следующими изменениями после временной ошибки', async ({ page }) => {
  await page.goto(`${CLIENT_URL}/login`);
  const login = page.waitForResponse(response =>
    new URL(response.url()).pathname === '/api/v1/auth/demo-login' && response.request().method() === 'POST',
  );
  await page.getByRole('button', { name: /Профиль-М/ }).click();
  const loginResponse = await login;
  expect(loginResponse.ok()).toBeTruthy();
  const { accessToken } = await loginResponse.json();
  await expect(page.getByRole('navigation', { name: 'Основная навигация' })).toBeVisible();

  // Создаём отдельный синтетический черновик; дальнейшие изменения выполняются в настоящем интерфейсе.
  const created = await page.request.post(`${CLIENT_URL}/api/v1/client/applications`, {
    headers: { Authorization: `Bearer ${accessToken}` },
    data: { productCode: 'INVESTMENT', amount: 20_000_000, termMonths: 60, purpose: 'EQUIPMENT' },
  });
  expect(created.ok()).toBeTruthy();
  const draft = apiPayload(await created.json());
  const path = `/api/v1/client/applications/${draft.id}`;
  let patchCount = 0;
  let failedPatch: unknown;
  let retriedPatch: unknown;

  // Перехват ограничен PATCH именно этой заявки. Чтение заявки и остальные API работают через сервер.
  await page.route(url => url.pathname === path, async route => {
    const request = route.request();
    if (request.method() !== 'PATCH') {
      await route.continue();
      return;
    }
    patchCount++;
    if (patchCount === 1) {
      failedPatch = request.postDataJSON();
      await route.fulfill({
        status: 500,
        contentType: 'application/json',
        body: JSON.stringify({ code: 'SAVE_UNAVAILABLE', message: 'Временная ошибка сохранения' }),
      });
    } else {
      retriedPatch = request.postDataJSON();
      await route.continue();
    }
  });

  await page.goto(`${CLIENT_URL}/applications/${draft.id}`);
  await expect(page.getByRole('heading', { name: `Заявка ${draft.number}`, exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Далее', exact: true }).click();

  await field(page, 'Выручка за год').fill('86400000');
  await expect(page.getByText('Черновик не сохранился', { exact: true })).toBeVisible();
  expect(failedPatch).toMatchObject({ form: { finance: { annualRevenue: 86_400_000 } } });

  // Новый патч меняет другое поле той же вложенной формы. При повторе должны сохраниться оба поля.
  const saved = page.waitForResponse(response =>
    new URL(response.url()).pathname === path && response.request().method() === 'PATCH' && response.ok(),
  );
  await field(page, 'Чистая прибыль за год').fill('7400000');
  await field(page, 'Платежи по текущим кредитам в месяц').fill('0');
  await page.getByRole('button', { name: 'Далее', exact: true }).click();
  await saved;
  await expect(page.getByRole('heading', { name: 'Обеспечение', exact: true })).toBeVisible();
  await expect(page.getByText(/^Черновик сохранён · /)).toBeVisible();
  await expect(page.getByText('Черновик не сохранился', { exact: true })).toBeHidden();
  expect(retriedPatch).toMatchObject({
    form: { finance: { annualRevenue: 86_400_000, netProfit: 7_400_000 } },
  });

  // Проверяем сохранённые сервером данные после полной перезагрузки, а не только локальное состояние React.
  await page.reload();
  await expect(page.getByRole('heading', { name: `Заявка ${draft.number}`, exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Далее', exact: true }).click();
  await expect(field(page, 'Выручка за год')).toHaveValue(/^86\s*400\s*000$/);
  await expect(field(page, 'Чистая прибыль за год')).toHaveValue(/^7\s*400\s*000$/);
});

async function openDraft(page: Page) {
  await page.goto(`${CLIENT_URL}/login`);
  const login = page.waitForResponse(response => response.url().endsWith('/api/v1/auth/demo-login'));
  await page.getByRole('button', { name: /Профиль-М/ }).click();
  const { accessToken } = await (await login).json();
  await expect(page.getByRole('navigation', { name: 'Основная навигация' })).toBeVisible();
  const headers = { Authorization: `Bearer ${accessToken}` };
  const created = await page.request.post(`${CLIENT_URL}/api/v1/client/applications`, {
    headers, data: { productCode: 'INVESTMENT', amount: 20_000_000, termMonths: 60, purpose: 'EQUIPMENT' },
  });
  expect(created.ok()).toBeTruthy();
  const draft = apiPayload(await created.json());
  const path = `/api/v1/client/applications/${draft.id}`;
  await page.goto(`${CLIENT_URL}/applications/${draft.id}`);
  await expect(page.getByRole('heading', { name: `Заявка ${draft.number}`, exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Далее', exact: true }).click();
  return { draft, path, headers };
}

test('неудачное сохранение можно повторить без новых изменений формы', async ({ page }) => {
  const { path, headers } = await openDraft(page);
  let failed = false;
  await page.route(url => url.pathname === path, async route => {
    if (route.request().method() !== 'PATCH' || failed) return route.continue();
    failed = true;
    await route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({
      code: 'SAVE_UNAVAILABLE', message: 'Сохранение временно недоступно',
    }) });
  });
  await field(page, 'Выручка за год').fill('86400000');
  await expect(page.getByText('Черновик не сохранился', { exact: true })).toBeVisible();
  await expect(field(page, 'Выручка за год')).toHaveValue(/^86\s*400\s*000$/);
  await page.getByRole('button', { name: 'Повторить сохранение', exact: true }).click();
  await expect(page.getByText('Черновик не сохранился', { exact: true })).toBeHidden();
  const saved = apiPayload(await (await page.request.get(`${CLIENT_URL}${path}`, { headers })).json());
  expect(saved.form.finance.annualRevenue).toBe(86_400_000);
});

test('явное разрешение конфликта сохраняет местные поля и остальные поля другой вкладки', async ({ page }) => {
  const { path, headers } = await openDraft(page);
  const latest = apiPayload(await (await page.request.get(`${CLIENT_URL}${path}`, { headers })).json());
  await field(page, 'Выручка за год').fill('86400000');
  // Другой клиент меняет соседнее поле до автосохранения текущего окна.
  const remote = await page.request.patch(`${CLIENT_URL}${path}`, {
    headers: { ...headers, 'If-Match': String(latest.version) }, data: { form: { finance: { netProfit: 7_400_000 } } },
  });
  expect(remote.ok()).toBeTruthy();
  await expect(page.getByText('Черновик не сохранился', { exact: true })).toBeVisible();
  await expect(field(page, 'Выручка за год')).toHaveValue(/^86\s*400\s*000$/);
  await page.getByRole('button', { name: 'Сохранить мои изменения', exact: true }).click();
  await expect(page.getByText('Черновик не сохранился', { exact: true })).toBeHidden();
  await expect(field(page, 'Чистая прибыль за год')).toHaveValue(/^7\s*400\s*000$/);
  const saved = apiPayload(await (await page.request.get(`${CLIENT_URL}${path}`, { headers })).json());
  expect(saved.form.finance).toMatchObject({ annualRevenue: 86_400_000, netProfit: 7_400_000 });
  await page.reload();
  await page.getByRole('button', { name: 'Далее', exact: true }).click();
  await expect(field(page, 'Выручка за год')).toHaveValue(/^86\s*400\s*000$/);
  await expect(field(page, 'Чистая прибыль за год')).toHaveValue(/^7\s*400\s*000$/);
});
