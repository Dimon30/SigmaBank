import { expect, test, type Page } from '@playwright/test';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true });
const field = (page: Page, name: string) => page.getByRole('textbox', { name, exact: true });

test('клиент предоставляет доступ, агент применяет предложение помощника, клиент проверяет и отправляет заявку', async ({ page: client, browser }) => {
  await client.goto(`${clientUrl}/login`);
  await client.getByRole('button', { name: /Профиль-М/ }).click();
  await client.getByRole('navigation', { name: 'Основная навигация' })
    .getByRole('link', { name: 'Подобрать кредит', exact: true }).click();
  await client.getByRole('button', { name: /Купить оборудование или транспорт/ }).click();
  await field(client, 'Сумма').fill('20000000');
  await client.getByRole('combobox').click();
  await client.getByRole('option', { name: '60 месяцев', exact: true }).click();
  await button(client, 'Подобрать').click();
  await client.getByRole('article').filter({ has: client.getByRole('heading', { name: 'Инвестиционный кредит', exact: true }) })
    .getByRole('button', { name: 'Оформить заявку', exact: true }).click();
  await expect(client.getByRole('heading', { name: /^Заявка КЗ-/ })).toBeVisible();
  const number = (await client.getByRole('heading', { name: /^Заявка КЗ-/ }).innerText()).replace('Заявка ', '').trim();

  await button(client, 'Подключить агента').click();
  await client.getByLabel('Агент по продажам', { exact: true }).selectOption('demo-agent');
  await button(client, 'Предоставить доступ').click();
  await expect(client.getByText(/Агент готовит черновик/)).toBeVisible();

  const agentContext = await browser.newContext();
  try {
    const agent = await agentContext.newPage();
    await agent.goto(`${clientUrl}/sales/login`);
    await agent.getByRole('button', { name: /Анна Орлова/ }).click();
    await agent.getByRole('link', { name: `Открыть заявку ${number}`, exact: true }).click();
    await button(agent, 'ИИ-помощник').click();
    const saved: string[] = [];
    agent.on('request', (request) => {
      if (request.method() === 'PATCH' && new URL(request.url()).pathname.endsWith('/draft')) saved.push(request.url());
    });
    const unclear = 'Нужен кредит 20 млн или 21 млн рублей на оборудование на 48 месяцев';
    await field(agent, 'Задача клиента').fill(unclear);
    await button(agent, 'Предложить правки').click();
    await expect(field(agent, 'Ответ на уточнение')).toBeVisible();
    await expect(button(agent, 'Применить в черновик')).toHaveCount(0);
    await field(agent, 'Ответ на уточнение').fill('21 млн рублей');
    await button(agent, 'Исправить исходный текст').click();
    await expect(field(agent, 'Уточнённая задача')).toHaveValue(unclear + '. 21 млн рублей');
    await field(agent, 'Уточнённая задача').fill('Нужно 21 млн рублей на оборудование на 48 месяцев');
    await button(agent, 'Проверить уточнение').click();
    await expect(button(agent, 'Применить в черновик')).toBeEnabled();
    expect(saved).toHaveLength(0);
    await button(agent, 'Применить в черновик').click();
    await expect(field(agent, 'Срок, мес.')).toHaveValue('48');
    expect(saved).toHaveLength(1);
    await button(agent, 'Передать клиенту на проверку').click();
    await expect(button(agent, 'Передать клиенту на проверку')).toHaveCount(0);

    await client.bringToFront();
    const review = client.locator('section.sc-card').filter({ hasText: 'Черновик подготовлен. Проверьте условия' });
    await expect(review).toBeVisible();
    await expect(review).toContainText(/21\s?000\s?000/);
    await expect(review).toContainText('48 месяцев');
    await button(client, 'Далее').click();
    await field(client, 'Выручка за год').fill('86400000');
    await field(client, 'Чистая прибыль за год').fill('7400000');
    await field(client, 'Платежи по текущим кредитам в месяц').fill('405000');
    await button(client, 'Далее').click();
    await client.getByRole('combobox').first().click();
    await client.getByText('Оборудование', { exact: true }).click();
    await field(client, 'Примерная стоимость').fill('22000000');
    await button(client, 'Далее').click();
    await client.getByText(/Согласен на получение банком моей кредитной истории/).click();
    await client.getByText('Подтверждаю, что сведения в заявке достоверны').click();
    const submitted = client.waitForResponse((r) => r.request().method() === 'POST' && new URL(r.url()).pathname.endsWith('/submit'));
    await button(client, 'Отправить заявку').click();
    expect((await submitted).ok()).toBe(true);
    await expect(review).toHaveCount(0);
    await button(client, 'Отозвать доступ').click();
    await expect(button(client, 'Отозвать доступ')).toHaveCount(0);
    await agent.bringToFront();
    await button(agent, 'Обновить').click();
    await expect(agent.getByText(/Доступ к этой заявке закрыт/)).toBeVisible();
  } finally {
    await agentContext.close();
  }
});
