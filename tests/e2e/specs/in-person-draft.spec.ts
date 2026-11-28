import { randomUUID } from 'node:crypto';
import { expect, test, type Page } from '../fixtures';
import { registerTestCompany, unusedCompanyInn } from './registration';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
const bankUrl = process.env.BANK_URL ?? 'http://localhost:3001';

async function createAtMeeting(agent: Page, inn: string, description: string) {
  await agent.goto(clientUrl + '/sales/login');
  await agent.getByRole('button', { name: /Анна Орлова/ }).click();
  await agent.getByRole('button', { name: 'Подготовить черновик' }).click();
  await agent.getByRole('textbox', { name: 'ИНН организации или ИП' }).fill(inn);
  await agent.getByRole('combobox', { name: 'Кредитный продукт' }).selectOption('EXPRESS');
  await agent.getByRole('combobox', { name: 'Цель кредита' }).selectOption('WORKING_CAPITAL');
  await agent.getByRole('textbox', { name: 'Сумма кредита' }).fill('1500000');
  await agent.getByRole('combobox', { name: 'Срок кредита' }).selectOption('24');
  await agent.getByRole('textbox', { name: 'Описание покупки или задачи' }).fill(description);
  const create = agent.getByRole('button', { name: 'Создать очный черновик' });
  await expect(create).toBeDisabled();
  await agent.getByRole('checkbox', { name: 'Паспорт сверен, данные совпадают' }).check();
  await create.click();
  await expect(agent.getByText(/^Черновик создан\./)).toBeVisible();
}

test('очная заявка до регистрации: клиент находит её после проверки полномочий и сам отправляет в банк', async ({ page: client, browser, request }) => {
  const inn = await unusedCompanyInn(request);
  const description = 'Закупка материалов ' + inn;
  const agent = await browser.newPage();
  const reviewer = await browser.newPage();
  try {
    await createAtMeeting(agent, inn, description);

    await client.goto(clientUrl + '/register');
    await registerTestCompany(client, request, inn);
    await expect(client).not.toHaveURL(/\/register/);
    await client.goto(clientUrl + '/applications');
    await client.getByRole('link', { name: /^Возможные заявки/ }).click();
    await expect(client.getByText('Возможные заявки появятся, когда банк подтвердит ваше право представлять компанию.')).toBeVisible();
    await expect(client.getByText(description, { exact: true })).toHaveCount(0);
    await expect(client.getByRole('button', { name: 'Продолжить оформление' })).toHaveCount(0);

    await reviewer.goto(bankUrl + '/login');
    await reviewer.getByRole('button', { name: /Руководов Олег Павлович/ }).click();
    await reviewer.getByRole('link', { name: 'Полномочия', exact: true }).click();
    const review = reviewer.locator('section').filter({ hasText: inn }).filter({ has: reviewer.getByRole('checkbox') }).last();
    await review.getByRole('checkbox', { name: 'Полномочия представителя проверены банком' }).check();
    await review.getByRole('button', { name: 'Подтвердить полномочия' }).click();
    await expect(review).toHaveCount(0);

    await client.reload();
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
    await agent.getByRole('button', { name: 'Обновить', exact: true }).click();
    await expect(agent.getByRole('listitem').filter({ hasText: description })).toContainText('Клиент отклонил черновик');
  } finally {
    await agent.close();
  }
});
