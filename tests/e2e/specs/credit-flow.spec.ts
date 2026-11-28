import { expect, test, type Page } from '../fixtures';
import { beginMetrics, finishAllMetrics } from '../browser-metrics';

test.afterEach(finishAllMetrics);

const CLIENT_URL = process.env.CLIENT_URL ?? 'http://localhost:3000';
const BANK_URL = process.env.BANK_URL ?? 'http://localhost:3001';

/** Поле ввода по подписи: у полей дизайн-системы подпись связана с input. */
const field = (page: Page, label: string) => page.getByRole('textbox', { name: label, exact: true });

test('сквозной путь: заявка клиента → решение аналитика → подпись и выдача, без перезагрузок', async ({ browser }) => {
  // ---- Кабинет клиента: ООО «Профиль-М», инвестиционный кредит на 20 млн — выше лимита автоматического решения
  const client = await (await browser.newContext()).newPage();
  await beginMetrics(client, 'client-web');
  await client.goto(`${CLIENT_URL}/login`);
  await client.getByRole('button', { name: /Профиль-М/ }).click();
  const creditLink = client.getByRole('navigation', { name: 'Основная навигация' })
    .getByRole('link', { name: 'Подобрать кредит', exact: true });
  await expect(creditLink).toBeVisible();

  await creditLink.click();
  await client.getByRole('button', { name: /Купить оборудование или транспорт/ }).click();
  await field(client, 'Сумма').fill('20000000');
  await client.getByRole('combobox').click();
  await client.getByRole('option', { name: '60 месяцев', exact: true }).click();
  await client.getByRole('button', { name: 'Подобрать' }).click();
  await client.getByRole('article').filter({
    has: client.getByRole('heading', { name: 'Инвестиционный кредит', exact: true }),
  }).getByRole('button', { name: 'Оформить заявку', exact: true }).click();

  // Мастер: условия → финансы → обеспечение → проверка и отправка
  await expect(client.getByRole('heading', { name: /Заявка КЗ-/ })).toBeVisible();
  const number = (await client.getByRole('heading', { name: /Заявка КЗ-/ }).textContent())!.replace('Заявка ', '').trim();
  await client.getByRole('button', { name: 'Далее' }).click();

  await field(client, 'Выручка за год').fill('86400000');
  await field(client, 'Чистая прибыль за год').fill('7400000');
  await field(client, 'Платежи по текущим кредитам в месяц').fill('405000');
  await client.getByRole('button', { name: 'Далее' }).click();

  await client.getByRole('combobox').first().click();
  await client.getByText('Оборудование', { exact: true }).click();
  await field(client, 'Примерная стоимость').fill('22000000');
  await client.getByRole('button', { name: 'Далее' }).click();

  await client.getByText(/Согласен на получение банком моей кредитной истории/).click();
  await client.getByText('Подтверждаю, что сведения в заявке достоверны').click();
  await client.getByRole('button', { name: 'Отправить заявку' }).click();

  // Конвейер: проверки, источники, скоринг — сумма выше авто-лимита, заявка уходит специалисту
  await expect(client.getByRole('heading', { name: 'Специалист банка рассматривает заявку', exact: true }))
    .toBeVisible({ timeout: 60_000 });

  // ---- Рабочее место: аналитик берёт заявку и одобряет
  const bank = await (await browser.newContext()).newPage();
  await beginMetrics(bank, 'bank-web');
  // По новой модели руководитель назначает заявку, затем она появляется в очереди аналитика.
  const headLogin = await bank.request.post(`${BANK_URL}/api/v1/auth/demo-login`, { data: { login: 'head' } });
  expect(headLogin.ok()).toBeTruthy();
  const headToken = (await headLogin.json()).accessToken;
  const analystLogin = await bank.request.post(`${BANK_URL}/api/v1/auth/demo-login`, { data: { login: 'analyst' } });
  expect(analystLogin.ok()).toBeTruthy();
  const analystToken = (await analystLogin.json()).accessToken;
  const analystMe = await bank.request.get(`${BANK_URL}/api/v1/auth/me`, { headers: { Authorization: `Bearer ${analystToken}` } });
  expect(analystMe.ok()).toBeTruthy();
  const applicationId = new URL(client.url()).pathname.split('/').pop();
  const assignment = await bank.request.post(`${BANK_URL}/api/v1/bank/applications/${applicationId}/assign/${(await analystMe.json()).id}`,
    { headers: { Authorization: `Bearer ${headToken}` } });
  expect(assignment.ok()).toBeTruthy();
  await bank.goto(`${BANK_URL}/login`);
  await bank.getByRole('button', { name: /Аналитикова Мария Викторовна/ }).click();
  await expect(bank.getByRole('heading', { name: 'Очередь заявок' })).toBeVisible();
  await bank.getByRole('row', { name: new RegExp(number) }).click();
  await expect(bank.getByRole('heading', { name: new RegExp(number) })).toBeVisible();
  await expect(bank.getByText('Сумма выше авто-лимита').or(bank.getByText(/больше лимита автоматического решения/)).first()).toBeVisible();
  await expect(bank.getByText(/В работе у: Аналитикова/)).toBeVisible();
  await bank.getByRole('button', { name: 'Принять решение' }).click();

  // ---- Клиент видит решение без перезагрузки страницы (SSE), принимает и подписывает
  await expect(client.getByRole('heading', { name: 'Кредит одобрен — проверьте условия', exact: true })).toBeVisible();
  await client.getByRole('button', { name: 'Принять предложение' }).click();
  await client.getByLabel('Пароль от кабинета').fill('demo1234');
  await client.getByRole('button', { name: 'Подписать договор' }).click();
  await expect(client.getByRole('heading', { name: 'Деньги зачислены на расчётный счёт', exact: true }))
    .toBeVisible({ timeout: 60_000 });
  await expect(client.getByText(/Кредитный договор КД-/)).toBeVisible();

  // ---- В досье аналитика без перезагрузки — договор и выдача
  await expect(bank.getByText(/Договор КД-/).first()).toBeVisible();
});
