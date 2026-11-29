import { randomUUID } from 'node:crypto';
import { expect, test, type Page } from '../fixtures';
import { registerTestCompany, unusedCompanyInn } from './registration';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
const bankUrl = process.env.BANK_URL ?? 'http://localhost:3001';

async function createAtMeeting(agent: Page, inn: string, description: string) {
  await agent.goto(clientUrl + '/sales/login');
  await agent.getByRole('button', { name: /Анна Орлова/ }).click();
  const lookup = agent.waitForResponse(response => {
    const url = new URL(response.url());
    return url.pathname === '/api/v1/sales/company-lookup' && url.searchParams.get('inn') === inn;
  });
  await agent.getByRole('textbox', { name: 'ИНН организации или ИП' }).fill(inn);
  const response = await lookup;
  expect(response.status()).toBe(200);
  const company = await response.json();
  expect(company).toMatchObject({ inn, active: true, name: expect.any(String), representativeName: expect.any(String) });
  const card = agent.getByRole('region', { name: 'Сведения о бизнесе' });
  await expect(card).toContainText(company.name);
  await expect(card).toContainText(company.ogrn);
  await expect(card).toContainText(company.representativeName);
  const next = agent.getByRole('button', { name: 'Перейти к условиям' });
  await expect(next).toBeDisabled();
  await agent.getByRole('checkbox', { name: 'ФИО в паспорте совпадает с ФИО из реестра' }).check();
  await next.click();
  await agent.getByLabel('Кредитный продукт', { exact: true }).click();
  await agent.getByRole('option', { name: 'Экспресс-кредит', exact: true }).click();
  await agent.getByLabel('Цель кредита', { exact: true }).click();
  await agent.getByRole('option', { name: 'Пополнить оборотные средства', exact: true }).click();
  await agent.getByRole('textbox', { name: 'Сумма кредита' }).fill('1500000');
  await agent.getByLabel('Срок кредита', { exact: true }).click();
  await agent.getByRole('option', { name: '24 месяца', exact: true }).click();
  await agent.getByRole('textbox', { name: 'Описание покупки или задачи' }).fill(description);
  const create = agent.getByRole('button', { name: 'Создать очный черновик' });
  await create.click();
  await expect(agent.getByText(/^Черновик создан\./)).toBeVisible();
  await expect(agent.getByText(new RegExp('Черновик № [0-9A-F]{8} · ИНН ' + inn))).toBeVisible();
}

test('очная заявка до регистрации: клиент находит её после проверки полномочий и сам отправляет в банк', async ({ page: client, browser, request }) => {
  const inn = await unusedCompanyInn(request);
  const description = 'Закупка материалов ' + inn;
  const agent = await browser.newPage();
  const reviewer = await browser.newPage();
  try {
    await createAtMeeting(agent, inn, description);
    await agent.getByRole('button', { name: 'Начать следующую встречу' }).click();
    await expect(agent.getByRole('textbox', { name: 'ИНН организации или ИП' })).toHaveValue('');
    await expect(agent.getByRole('checkbox', { name: 'ФИО в паспорте совпадает с ФИО из реестра' })).not.toBeChecked();

    await client.goto(clientUrl + '/register');
    await registerTestCompany(client, request, inn);
    await expect(client).not.toHaveURL(/\/register/);
    await client.getByRole('link', { name: 'Возможные заявки от агента', exact: true }).click();
    await expect(client).toHaveURL(clientUrl + '/applications?section=possible');
    await expect(client.getByText('Возможные заявки появятся, когда банк подтвердит ваше право представлять компанию.')).toBeVisible();
    await expect(client.getByText(description, { exact: true })).toHaveCount(0);
    await expect(client.getByRole('button', { name: 'Продолжить оформление' })).toHaveCount(0);

    await reviewer.goto(bankUrl + '/login');
    await reviewer.getByLabel('Логин', { exact: true }).fill('head');
    await reviewer.getByLabel('Пароль', { exact: true }).fill('demo1234');
    await reviewer.getByRole('button', { name: 'Войти', exact: true }).click();
    await reviewer.getByRole('link', { name: 'Полномочия', exact: true }).click();
    const review = reviewer.locator('section').filter({ hasText: inn }).filter({ has: reviewer.getByRole('checkbox') }).last();
    await review.getByRole('checkbox', { name: 'Полномочия представителя проверены банком' }).check();
    await review.getByRole('button', { name: 'Подтвердить полномочия' }).click();
    await expect(review).toHaveCount(0);

    await client.bringToFront();
    await expect(client.getByText(description, { exact: true })).toBeVisible();
    await client.getByRole('button', { name: 'Продолжить оформление' }).click();
    await expect(client.getByRole('heading', { name: /^Заявка КЗ-/ })).toBeVisible();
    await expect(client.getByRole('textbox', { name: 'Сумма', exact: true })).toHaveValue(/1\D?500\D?000/);
    const next = client.getByRole('button', { name: 'Далее', exact: true });
    await next.click();
    await client.getByRole('textbox', { name: 'Выручка за год' }).fill('20000000');
    await client.getByRole('textbox', { name: 'Чистая прибыль за год' }).fill('3000000');
    await client.getByRole('textbox', { name: 'Платежи по текущим кредитам в месяц' }).fill('10000');
    await next.click();
    await next.click();
    await client.getByText(/Согласен на получение банком моей кредитной истории/).click();
    await client.getByText('Подтверждаю, что сведения в заявке достоверны').click();
    const sent = client.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith('/submit'));
    await client.getByRole('button', { name: 'Отправить заявку', exact: true }).click();
    const response = await sent;
    expect(response.ok()).toBeTruthy();
    expect((await response.json()).details.lifecycle.submittedAt).toEqual(expect.any(String));
  } finally {
    await agent.close();
    await reviewer.close();
  }
});

test('действующий клиент может отклонить очный черновик, агент видит отказ', async ({ page: client, browser }) => {
  const agent = await browser.newPage();
  const description = 'Пополнение запасов ' + randomUUID();
  try {
    await createAtMeeting(agent, '0199100220', description);
    await client.goto(clientUrl + '/login');
    await client.getByRole('button', { name: /Профиль-М/ }).click();
    await client.getByRole('link', { name: 'Мои заявки', exact: true }).first().click();
    await client.getByRole('link', { name: /^Возможные заявки/ }).click();
    const item = client.getByRole('listitem').filter({ hasText: description });
    await item.getByRole('button', { name: 'Это не моя заявка' }).click();
    await item.getByRole('button', { name: 'Назад' }).click();
    await item.getByRole('button', { name: 'Это не моя заявка' }).click();
    await item.getByRole('button', { name: 'Отклонить черновик' }).click();
    await expect(client.getByText('Черновик отклонён.', { exact: true })).toBeVisible();
    await expect(item).toHaveCount(0);
    await expect(agent.getByText(description, { exact: true })).toHaveCount(0);
    await agent.getByRole('link', { name: 'Очные черновики', exact: true }).click();
    await expect(agent.getByRole('listitem').filter({ hasText: description })).toContainText('Клиент отклонил черновик');
    await agent.getByRole('link', { name: 'Очная встреча', exact: true }).click();
    await expect(agent.getByText(description, { exact: true })).not.toBeVisible();
  } finally {
    await agent.close();
  }
});

test('очная встреча на телефоне: проверка ИНН до условий и повторная сверка при смене компании', async ({ page: agent }) => {
  await agent.setViewportSize({ width: 360, height: 800 });
  const registrationLookups: string[] = [];
  const agentLookups: string[] = [];
  let orderRequests = 0;
  let historyReads = 0;
  await agent.route('**/api/v1/sales/orders', async route => {
    orderRequests++;
    await route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"Заказы временно недоступны"}' });
  });
  agent.on('request', request => {
    const url = new URL(request.url());
    const path = url.pathname;
    if (path === '/api/v1/auth/registration/company') registrationLookups.push(request.url());
    if (path === '/api/v1/sales/company-lookup') agentLookups.push(url.searchParams.get('inn') ?? '');
    if (path === '/api/v1/sales/in-person-drafts' && request.method() === 'GET') historyReads++;
  });
  await agent.goto(clientUrl + '/sales/login');
  await agent.getByRole('button', { name: /Анна Орлова/ }).click();
  const inn = agent.getByRole('textbox', { name: 'ИНН организации или ИП' });
  const checked = agent.getByRole('checkbox', { name: 'ФИО в паспорте совпадает с ФИО из реестра' });
  const next = agent.getByRole('button', { name: 'Перейти к условиям' });
  await inn.fill('0199100221');
  await expect(next).toBeDisabled();
  await expect(checked).toBeDisabled();
  await inn.fill('019910010109');
  await checked.check();
  await next.click();
  const product = agent.getByLabel('Кредитный продукт', { exact: true });
  await product.click();
  await agent.getByRole('option', { name: 'Экспресс-кредит', exact: true }).click();
  expect(orderRequests).toBe(0);
  expect(historyReads).toBe(0);
  const ordersFailed = agent.waitForResponse(r => r.url().endsWith('/api/v1/sales/orders') && r.status() === 503);
  await agent.getByRole('link', { name: 'Заказы магазина', exact: true }).click();
  await ordersFailed;
  await agent.getByRole('link', { name: 'Очная встреча', exact: true }).click();
  await expect(product).toContainText('Экспресс-кредит');
  await agent.getByRole('button', { name: 'Изменить ИНН' }).click();
  await inn.fill('0199100220');
  await expect(checked).not.toBeChecked();
  await expect(next).toBeDisabled();
  await expect(agent.getByRole('button', { name: 'Создать приглашение' })).toHaveCount(0);
  await expect(agent.getByRole('button', { name: 'Создать заказ для клиента' })).toHaveCount(0);
  await expect(checked).toBeEnabled();
  await expect(checked).not.toBeChecked();
  await expect(next).toBeDisabled();
  expect(agentLookups).toContain('019910010109');
  expect(agentLookups).toContain('0199100220');
  expect(agentLookups).not.toContain('0199100221');
  expect(registrationLookups).toEqual([]);
  expect(await agent.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
