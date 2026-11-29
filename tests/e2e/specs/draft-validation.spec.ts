import { apiPayload } from '../../../frontend/shared/src/api/viewModels';
import { expect, test } from '../fixtures';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
test.setTimeout(90_000);

test('заявка проверяется на каждом шаге, меню не обходит ограничения, тестовый PDF заполняет выручку', async ({ page, request }) => {
  const session = await (await request.post(`${clientUrl}/api/v1/auth/demo-login`, { data: { login: 'demo-metal' } })).json();
  const headers = { Authorization: `Bearer ${session.accessToken}` };
  const response = await request.post(`${clientUrl}/api/v1/client/applications`, {
    headers, data: { productCode: 'INVESTMENT', amount: 20000000, termMonths: 60, purpose: 'EQUIPMENT' },
  });
  expect(response.ok()).toBeTruthy();
  const draft = apiPayload(await response.json());
  await page.addInitScript(session => sessionStorage.setItem('sc-client-session', JSON.stringify(session)), session);
  const next = page.getByRole('button', { name: 'Далее', exact: true });
  const steps = page.locator('.sc-wizard__steps').getByRole('button');
  try {
    await page.goto(`${clientUrl}/applications/${draft.id}`);
    await page.getByLabel('Сумма', { exact: true }).fill('1');
    await expect(next).toBeDisabled();
    await expect(steps.nth(1)).toBeDisabled();
    await expect(steps.nth(3)).toBeDisabled();
    await expect(page.getByText(/Сумма по продукту — от/).first()).toBeVisible();
    await page.getByLabel('Сумма', { exact: true }).fill('20000000');
    await expect(next).toBeEnabled();
    await next.click();
    await expect(page.getByLabel('Выручка за год', { exact: true })).toBeVisible();
    await expect(next).toBeDisabled();
    await expect(steps.nth(2)).toBeDisabled();

    const download = page.waitForEvent('download');
    await page.getByRole('button', { name: 'Скачать тестовый файл с выручкой', exact: true }).click();
    expect((await download).suggestedFilename()).toContain('Тестовая выручка');
    await page.getByLabel('Выручка за год', { exact: true }).fill('abc');
    await page.getByRole('button', { name: 'Прикрепить тестовый файл', exact: true }).click();
    await expect(page.getByLabel('Выручка за год', { exact: true })).toHaveValue(/86\D?400\D?000/);
    await page.getByLabel('Платежи по текущим кредитам в месяц', { exact: true }).fill('0');
    await page.getByLabel('Чистая прибыль за год', { exact: true }).fill('abc');
    await expect(next).toBeDisabled();
    await page.getByLabel('Чистая прибыль за год', { exact: true }).fill('-50000');
    await page.getByLabel('Сотрудников', { exact: true }).fill('1.5');
    await expect(next).toBeDisabled();
    await expect(page.getByText('Число сотрудников — целое неотрицательное число').first()).toBeVisible();
    await page.getByRole('button', { name: 'Назад', exact: true }).click();
    await next.click();
    await expect(page.getByLabel('Сотрудников', { exact: true })).toHaveValue('');
    await page.getByLabel('Сотрудников', { exact: true }).fill('3');
    await expect(next).toBeEnabled();
    await next.click();

    await expect(page.getByRole('heading', { name: 'Обеспечение', exact: true })).toBeVisible();
    await expect(next).toBeDisabled();
    await page.getByRole('combobox').click();
    await page.getByRole('option', { name: 'Оборудование', exact: true }).click();
    await page.getByLabel('Примерная стоимость', { exact: true }).fill('22000000');
    await expect(next).toBeEnabled();
    await next.click();
    const submit = page.getByRole('button', { name: 'Отправить заявку', exact: true });
    await expect(submit).toBeDisabled();
    await page.getByText(/Согласен на получение банком моей кредитной истории/).click();
    await expect(submit).toBeDisabled();
    await page.getByText('Подтверждаю, что сведения в заявке достоверны').click();
    await expect(submit).toBeEnabled();
    await steps.nth(0).click();
    await page.getByLabel('Сумма', { exact: true }).fill('0');
    await expect(next).toBeDisabled();
    await expect(steps.nth(3)).toBeDisabled();
  } finally {
    await request.post(`${clientUrl}/api/v1/client/applications/${draft.id}/cancel`, { headers });
  }
});

test('ошибка загрузки компании блокирует отправку и позволяет повторить запрос', async ({ page, request }) => {
  const session = await (await request.post(`${clientUrl}/api/v1/auth/demo-login`, { data: { login: 'demo-metal' } })).json();
  const headers = { Authorization: `Bearer ${session.accessToken}` };
  const created = await request.post(`${clientUrl}/api/v1/client/applications`, {
    headers, data: { productCode: 'INVESTMENT', amount: 20000000, termMonths: 60, purpose: 'EQUIPMENT' },
  });
  const draft = apiPayload(await created.json());
  const saved = await request.patch(`${clientUrl}/api/v1/client/applications/${draft.id}`, {
    headers: { ...headers, 'If-Match': String(draft.version) }, data: { bkiConsent: true, form: {
      finance: { annualRevenue: 86400000, monthlyLoanPayments: 405000 },
      collateral: { type: 'EQUIPMENT', value: 22000000 }, guarantee: { ownerGuarantee: true }, confirmations: { dataAccurate: true },
    } },
  });
  expect(saved.ok()).toBeTruthy();
  await page.addInitScript(session => sessionStorage.setItem('sc-client-session', JSON.stringify(session)), session);
  let unavailable = true;
  await page.route('**/api/v1/client/company', route => unavailable
    ? route.fulfill({ status: 503, json: { code: 'UNAVAILABLE', message: 'Компания временно недоступна' } })
    : route.continue());
  try {
    await page.goto(`${clientUrl}/applications/${draft.id}`);
    await page.locator('.sc-wizard__steps').getByRole('button').nth(3).click();
    await expect(page.getByText('Не удалось загрузить компанию', { exact: true })).toBeVisible();
    const submit = page.getByRole('button', { name: 'Отправить заявку', exact: true });
    await expect(submit).toBeDisabled();
    unavailable = false;
    await page.getByRole('button', { name: 'Повторить загрузку компании', exact: true }).click();
    await expect(submit).toBeEnabled();
  } finally {
    await request.post(`${clientUrl}/api/v1/client/applications/${draft.id}/cancel`, { headers });
  }
});
