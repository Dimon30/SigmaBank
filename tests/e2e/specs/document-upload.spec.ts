import { apiPayload } from '../../../frontend/shared/src/api/viewModels';
import { expect, test, type Page } from '../fixtures';

const CLIENT_URL = process.env.CLIENT_URL ?? 'http://localhost:3000';
const revenue = (page: Page) => page.getByRole('textbox', { name: 'Выручка за год', exact: true });
const input = (page: Page) => page.getByLabel('Загрузить документы', { exact: true });
const errorTitle = (page: Page) => page.getByText('Документ не загружен', { exact: true });

async function draftWithDocument(page: Page) {
  await page.goto(`${CLIENT_URL}/login`);
  const login = page.waitForResponse(response =>
    new URL(response.url()).pathname === '/api/v1/auth/demo-login' && response.request().method() === 'POST',
  );
  await page.getByRole('button', { name: /Профиль-М/ }).click();
  const { accessToken } = await (await login).json();
  const headers = { Authorization: `Bearer ${accessToken}` };
  const created = await page.request.post(`${CLIENT_URL}/api/v1/client/applications`, {
    headers, data: { productCode: 'INVESTMENT', amount: 20_000_000, termMonths: 60, purpose: 'EQUIPMENT' },
  });
  expect(created.ok()).toBeTruthy();
  const draft = apiPayload(await created.json());
  const documents = await page.request.get(`${CLIENT_URL}/api/v1/client/demo-documents`, { headers });
  expect(documents.ok()).toBeTruthy();
  const [document] = await documents.json();
  const file = await page.request.get(`${CLIENT_URL}/api/v1/client/demo-documents/${document.form}`, { headers });
  expect(file.ok()).toBeTruthy();
  await page.goto(`${CLIENT_URL}/applications/${draft.id}`);
  await expect(page.getByRole('heading', { name: `Заявка ${draft.number}`, exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Далее', exact: true }).click();
  await expect(revenue(page)).toBeVisible();
  return {
    draft, headers, document,
    file: { name: 'report.pdf', mimeType: 'application/pdf', buffer: await file.body() },
    uploadPath: `/api/v1/client/applications/${draft.id}/documents`,
  };
}

test('пакет файлов загружается последовательно и не затирает введённую во время ожидания выручку', async ({ page }) => {
  const { draft, headers, document, file, uploadPath } = await draftWithDocument(page);
  const scan = await page.request.get(`${CLIENT_URL}/api/v1/client/demo-documents/${document.form}?format=png`, { headers });
  expect(scan.ok()).toBeTruthy();
  const releases: Array<() => void> = [];
  let started = 0;
  await page.route(url => url.pathname === uploadPath, async route => {
    if (route.request().method() !== 'POST') return route.continue();
    started++;
    await new Promise<void>(resolve => { releases.push(resolve); });
    await route.continue();
  });

  try {
    await input(page).setInputFiles([file, { name: 'scan.png', mimeType: 'image/png', buffer: await scan.body() }]);
    await expect.poll(() => started).toBe(1);
    await expect(input(page)).toBeDisabled();
    await expect(page.getByRole('button', { name: document.title, exact: true })).toBeDisabled();
    await revenue(page).fill('87000000');
    releases[0]();
    await expect.poll(() => started).toBe(2);
    await expect(input(page)).toBeDisabled();
    await expect(revenue(page)).toHaveValue(/87\s*000\s*000/);
    releases[1]();
    await expect(input(page)).toBeEnabled();
    await expect(revenue(page)).toHaveValue(/87\s*000\s*000/);
    await expect(errorTitle(page)).toBeHidden();
    await expect.poll(async () => {
      const response = await page.request.get(`${CLIENT_URL}/api/v1/client/applications/${draft.id}`, { headers });
      const app = apiPayload(await response.json());
      return { count: app.documents.length, revenue: app.form.finance?.annualRevenue };
    }).toEqual({ count: 2, revenue: 87_000_000 });
  } finally {
    releases.forEach(release => release());
  }
});

test('ошибки файла и бухгалтерии сменяют друг друга и очищаются после успешного повтора', async ({ page }) => {
  const { draft, headers, document, uploadPath } = await draftWithDocument(page);
  // This case exercises HTTP error handling, so use a tiny deterministic file.
  // The downloaded demo PDF can exceed the client-side 10 MiB limit in CI.
  const uploadFile = { name: 'report.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF-1.4 test') };
  let attempt = 0;
  await page.route(url => url.pathname === uploadPath, async route => {
    if (route.request().method() !== 'POST') return route.continue();
    attempt++;
    if (attempt === 1) return route.fulfill({ status: 413, contentType: 'text/html', body: 'Too large' });
    if (attempt === 2) return route.fulfill({ status: 503, contentType: 'text/plain', body: 'Unavailable' });
    return route.continue();
  });
  await input(page).setInputFiles(uploadFile);
  await expect(page.getByText(/Файл больше 10 МБ/)).toBeVisible();
  await expect(input(page)).toBeEnabled();
  await input(page).setInputFiles(uploadFile);
  await expect(page.getByText(/Сервис загрузки временно недоступен/)).toBeVisible();
  await expect(page.getByText(/Файл больше 10 МБ/)).toBeHidden();

  let accountingAttempt = 0;
  await page.route(url => url.pathname === `/api/v1/client/demo-documents/${document.form}`, async route => {
    accountingAttempt++;
    if (accountingAttempt === 1) return route.abort('failed');
    if (accountingAttempt === 2) return route.fulfill({ status: 502, body: 'Unavailable' });
    return route.continue();
  });
  await page.getByRole('button', { name: document.title, exact: true }).click();
  await expect(page.getByText('Бухгалтерия не отдала документ', { exact: true })).toBeVisible();
  await expect(page.getByText(/Сервис загрузки временно недоступен/)).toBeHidden();
  await page.getByRole('button', { name: document.title, exact: true }).click();
  await expect(page.getByText('Бухгалтерия не отдала документ', { exact: true })).toBeVisible();
  await expect(input(page)).toBeEnabled();
  await page.getByRole('button', { name: document.title, exact: true }).click();
  await expect(input(page)).toBeEnabled();
  await expect(errorTitle(page)).toBeHidden();
  await expect.poll(async () => {
    const response = await page.request.get(`${CLIENT_URL}/api/v1/client/applications/${draft.id}`, { headers });
    const app = apiPayload(await response.json());
    return app.documents.length === 1 && app.form.finance?.annualRevenue > 0;
  }).toBeTruthy();
});

test('потерянный ответ удаления обновляет список документов с сервера без SSE', async ({ page }) => {
  await page.route('**/api/v1/events/stream', route => route.abort());
  const { draft, headers, file, uploadPath } = await draftWithDocument(page);
  const uploaded = await page.request.post(`${CLIENT_URL}${uploadPath}`, { headers, multipart: { file } });
  expect(uploaded.ok()).toBeTruthy();
  const document = await uploaded.json();
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Финансы бизнеса', exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Удалить', exact: true })).toBeVisible();
  let committed = false;
  await page.route(url => url.pathname === `${uploadPath}/${document.id}`, async route => {
    if (route.request().method() !== 'DELETE') return route.continue();
    const response = await route.fetch();
    expect(response.ok()).toBeTruthy();
    committed = true;
    await route.abort('connectionreset');
  });
  await page.getByRole('button', { name: 'Удалить', exact: true }).click();
  await expect.poll(() => committed).toBeTruthy();
  await expect(page.getByRole('button', { name: 'Удалить', exact: true })).toBeHidden();
  const saved = apiPayload(await (await page.request.get(`${CLIENT_URL}/api/v1/client/applications/${draft.id}`, { headers })).json());
  expect(saved.documents).toHaveLength(0);
});
