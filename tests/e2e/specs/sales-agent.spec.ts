import { expect, test, type Page } from '../fixtures';
import { openDecisionForm } from './underwriting';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
const bankUrl = process.env.BANK_URL ?? 'http://localhost:3001';
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true });
const field = (page: Page, name: string) => page.getByRole('textbox', { name, exact: true });

test('приглашение продавца → собственная заявка клиента с ИИ → договор → начисление', async ({ page: agent, browser }) => {
  test.setTimeout(210_000);
  const clientContext = await browser.newContext();
  const bankContext = await browser.newContext();
  try {
    await agent.goto(clientUrl + '/sales/login');
    await agent.getByRole('button', { name: /Анна Орлова/ }).click();
    await agent.getByRole('link', { name: 'Приглашения', exact: true }).click();
    const created = agent.waitForResponse((r) => r.request().method() === 'POST' && r.url().endsWith('/sales/referrals'));
    await button(agent, 'Создать приглашение').click();
    const { id } = await (await created).json() as { id: string };
    const item = agent.getByRole('listitem').filter({ hasText: id.slice(0, 8).toUpperCase() });
    await expect(item).toContainText('Приглашение создано');
    const tariff = /0,5\s*% от суммы кредита по договору, максимум 100\s000\s₽/;
    await expect(item).toContainText(tariff);
    const shareCard = agent.locator('section.sc-card').filter({ has: agent.getByRole('heading', { name: 'Пригласить клиента' }) });
    await expect(shareCard).toContainText(tariff);
    const invitation = await field(agent, 'Ссылка для клиента').inputValue();
    const nextCreated = agent.waitForResponse((r) => r.request().method() === 'POST' && r.url().endsWith('/sales/referrals'));
    await button(agent, 'Создать ещё одно приглашение').click();
    const other = await (await nextCreated).json() as { id: string };
    expect(other.id).not.toBe(id);
    const secondItem = agent.getByRole('listitem').filter({ hasText: other.id.slice(0, 8).toUpperCase() });
    await expect(secondItem).toContainText('Приглашение создано');

    const client = await clientContext.newPage();
    await client.goto(invitation);
    await expect(client.getByRole('heading', { name: 'Вас приглашает Анна Орлова' })).toBeVisible();
    await expect(button(client, 'Зарегистрироваться в SigmaBank')).toBeVisible();
    await button(client, 'Войти').click();
    await client.getByRole('button', { name: /Профиль-М/ }).click();
    await expect(client.getByRole('heading', { name: /Вас приглашает Анна Орлова/ })).toBeVisible();
    await button(client, 'Начать заявку по приглашению').click();
    const heading = client.getByRole('heading', { name: /^Заявка КЗ-/ });
    await expect(heading).toBeVisible();
    const number = (await heading.innerText()).replace('Заявка ', '').trim();
    const draftUrl = client.url();
    await client.goto(invitation);
    await client.getByRole('link', { name: 'Открыть мою заявку' }).click();
    await expect(client).toHaveURL(draftUrl);

    const terms = client.locator('section.sc-card').filter({ has: client.getByRole('heading', { name: 'Условия кредита', exact: true }) });
    await terms.getByRole('combobox').nth(0).click();
    await client.getByRole('option', { name: /Инвестиционный кредит/ }).click();
    await terms.getByRole('combobox').nth(1).click();
    await client.getByRole('option', { name: 'Купить оборудование или транспорт', exact: true }).click();
    await button(client, 'ИИ-помощник по заявке').click();
    let writes = 0;
    const draftEndpoint = '/api/v1/client' + new URL(draftUrl).pathname;
    client.on('request', (r) => { if (r.method() === 'PATCH' && new URL(r.url()).pathname === draftEndpoint) writes++; });
    await field(client, 'Задача бизнеса').fill('Нужен кредит 20 млн рублей на станок на 60 месяцев');
    await button(client, 'Предложить правки').click();
    await expect(button(client, 'Применить в черновик')).toBeEnabled();
    expect(writes).toBe(0);
    await button(client, 'Применить в черновик').click();
    await expect(client.getByText('Изменения сохранены в вашей заявке')).toBeVisible();
    expect(writes).toBe(1);
    await expect(field(client, 'Сумма')).toHaveValue(/20\D?000\D?000/);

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
    await button(client, 'Отправить заявку').click();
    await expect(client.getByRole('heading', { name: 'Специалист банка рассматривает заявку', exact: true }))
      .toBeVisible({ timeout: 60_000 });

    const attribution = 'Заявка начата по приглашению агента';
    await expect(client.getByText(attribution, { exact: true })).toHaveCount(1);

    const bank = await bankContext.newPage();
    await bank.goto(bankUrl + '/login');
    await bank.getByRole('button', { name: /Аналитикова Мария Викторовна/ }).click();
    await bank.getByRole('row', { name: new RegExp(number) }).click();
    await expect(bank.getByText(attribution, { exact: true })).toHaveCount(1);
    await openDecisionForm(bank);
    await field(bank, 'Сумма, ₽').fill('15000000');
    await button(bank, 'Принять решение').click();
    await button(client, 'Принять предложение').click();
    await button(agent, 'Обновить').click();
    await expect(item).toContainText('Условия одобрены');
    await expect(item).toContainText(tariff);
    await client.getByLabel('Пароль от кабинета').fill('demo1234');
    await button(client, 'Подписать договор').click();
    await expect(client.getByRole('heading', { name: 'Деньги зачислены на расчётный счёт', exact: true }))
      .toBeVisible({ timeout: 60_000 });

    await agent.bringToFront();
    await button(agent, 'Обновить').click();
    await expect(item).toContainText('Кредит выдан');
    await expect(item).toContainText(/Начислено 75\s000\s₽/);
    await expect(secondItem).toContainText('Приглашение создано');
    await expect(agent.getByText(number, { exact: false })).toHaveCount(0);
  } finally {
    await Promise.all([clientContext.close(), bankContext.close()]);
  }
});
