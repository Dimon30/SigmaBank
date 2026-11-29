import { randomUUID } from 'node:crypto';
import { expect, test, type Page } from '../fixtures';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
const companyInn = '0199100220';
const financing = 1_500_000.25;

async function openTermsFor(agent: Page, inn: string) {
  const field = agent.getByRole('textbox', { name: 'ИНН организации или ИП' });
  await field.fill('');
  const lookup = agent.waitForResponse(response => {
    const url = new URL(response.url());
    return url.pathname === '/api/v1/sales/company-lookup' && url.searchParams.get('inn') === inn;
  });
  await field.fill(inn);
  const response = await lookup;
  expect(response.ok()).toBeTruthy();
  const company = await response.json();
  expect(company).toMatchObject({ inn, active: true });
  await expect(agent.getByRole('region', { name: 'Сведения о бизнесе' })).toContainText(company.name);
  await expect(agent.getByRole('checkbox', { name: /ФИО в паспорте/ })).toHaveCount(0);
  await agent.getByRole('button', { name: 'Перейти к условиям' }).click();
}

async function prepareOrder(agent: Page) {
  const subject = 'Закупка расходных материалов ' + randomUUID();
  await agent.goto(clientUrl + '/sales/login');
  await agent.getByRole('button', { name: /Анна Орлова/ }).click();
  await agent.getByRole('radio', { name: 'Закупщик', exact: true }).check();

  await openTermsFor(agent, companyInn);
  await agent.getByRole('textbox', { name: 'Предмет заказа' }).fill(subject);
  await agent.getByRole('textbox', { name: 'Стоимость заказа' }).fill('1800000,75');
  await agent.getByRole('textbox', { name: 'Собственные средства' }).fill('300000,50');
  await agent.getByRole('combobox', { name: 'Кредитный продукт' }).selectOption('EXPRESS');
  await agent.getByRole('combobox', { name: 'Цель кредита' }).selectOption('WORKING_CAPITAL');
  await agent.getByRole('combobox', { name: 'Срок кредита' }).selectOption('24');
  await expect(agent.getByText('Сумма финансирования', { exact: true })).toBeVisible();
  await expect(agent.getByText(/^1\s*500\s*000,25\s*₽$/)).toBeVisible();

  return subject;
}

async function saveOrder(agent: Page) {
  const subject = await prepareOrder(agent);
  const saved = agent.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith('/sales/in-person-drafts'));
  await agent.getByRole('button', { name: 'Сохранить заказ для директора' }).click();
  const order = await saved;
  expect(order.ok()).toBeTruthy();
  const purchaseOrder = { item: subject, price: 1_800_000.75, ownContribution: 300_000.50 };
  expect(order.request().postDataJSON()).toMatchObject({ inn: companyInn, amount: financing, passportChecked: false, purchaseOrder });
  const data = await order.json();
  expect(data).toMatchObject({ id: expect.any(String), inn: companyInn, amount: financing, status: 'PENDING', purchaseOrder });
  await expect(agent.getByText('Заказ сохранён для директора.', { exact: true })).toBeVisible();
  return { id: data.id as string, subject };
}

async function openPossibleOrders(page: Page, account: RegExp) {
  await page.goto(clientUrl + '/login');
  await page.getByRole('button', { name: account }).click();
  const loaded = page.waitForResponse(r => r.request().method() === 'GET' && r.url().endsWith('/client/possible-applications'));
  await page.getByRole('link', { name: 'Мои заявки', exact: true }).first().click();
  await page.getByRole('link', { name: /^Возможные заявки/ }).click();
  await expect(page.getByRole('heading', { name: 'Возможные заявки', exact: true })).toBeVisible();
  const response = await loaded;
  expect(response.ok()).toBeTruthy();
  const list = await response.json();
  expect(list.authorityConfirmed).toBe(true);
  return list.items as { id: string }[];
}

test('заказ закупщика без личного кабинета принимает и отправляет в банк директор компании', async ({ page: director, browser }) => {
  const agent = await browser.newPage();
  try {
    const { id, subject } = await saveOrder(agent);
    const orders = await openPossibleOrders(director, /Профиль-М/);
    expect(orders).toContainEqual(expect.objectContaining({ id }));
    const order = director.getByRole('listitem').filter({ hasText: subject });
    await expect(order.getByText('Заказ для вашей компании', { exact: true })).toBeVisible();
    await expect(order).toContainText(/Агент\s*Анна Орлова/);
    await expect(order).toContainText(/Стоимость заказа\s*1\s*800\s*000,75\s*₽/);
    await expect(order).toContainText(/Собственные средства\s*300\s*000,50?\s*₽/);
    await expect(order).toContainText(/Сумма финансирования\s*1\s*500\s*000,25\s*₽/);

    const draft = director.waitForResponse(r => r.request().method() === 'GET' &&
      /\/client\/applications\/[\da-f-]+$/.test(new URL(r.url()).pathname));
    await order.getByRole('button', { name: 'Продолжить оформление' }).click();
    const beforeSubmission = await draft;
    expect(beforeSubmission.ok()).toBeTruthy();
    expect((await beforeSubmission.json()).details).toMatchObject({
      form: { amount: financing }, lifecycle: { submittedAt: null },
    });
    await expect(director.getByRole('heading', { name: /^Заявка КЗ-/ })).toBeVisible();
    await expect(director.getByRole('textbox', { name: 'Сумма', exact: true })).toHaveValue(/^1\s*500\s*000,25$/);

    const next = director.getByRole('button', { name: 'Далее', exact: true });
    await next.click();
    await director.getByRole('textbox', { name: 'Выручка за год' }).fill('20000000');
    await director.getByRole('textbox', { name: 'Чистая прибыль за год' }).fill('3000000');
    await director.getByRole('textbox', { name: 'Платежи по текущим кредитам в месяц' }).fill('10000');
    await next.click();
    await next.click();
    await expect(director.getByText('Сумма и срок', { exact: true })).toBeVisible();
    await expect(director.getByText(/^1\s*500\s*000,25\s*₽\s*·\s*24 месяца$/)).toBeVisible();
    await director.getByText(/Согласен на получение банком моей кредитной истории/).click();
    await director.getByText('Подтверждаю, что сведения в заявке достоверны').click();
    const sent = director.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith('/submit'));
    await director.getByRole('button', { name: 'Отправить заявку', exact: true }).click();
    const submitted = await sent;
    expect(submitted.ok()).toBeTruthy();
    expect((await submitted.json()).details).toMatchObject({
      form: { amount: financing }, lifecycle: { submittedAt: expect.any(String) },
    });
  } finally {
    await agent.close();
  }
});

test('заказ скрыт от другой компании, а директор покупателя может отклонить его до подачи', async ({ page: director, browser }) => {
  const agent = await browser.newPage();
  const otherCompany = await browser.newPage();
  try {
    const { id, subject } = await saveOrder(agent);
    const otherOrders = await openPossibleOrders(otherCompany, /Кофейня/);
    expect(otherOrders.map(order => order.id)).not.toContain(id);
    await expect(otherCompany.getByRole('listitem').filter({ hasText: subject })).toHaveCount(0);

    await openPossibleOrders(director, /Профиль-М/);
    const order = director.getByRole('listitem').filter({ hasText: subject });
    await order.getByRole('button', { name: 'Это не наш заказ' }).click();
    const declined = director.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith('/' + id + '/decline'));
    await order.getByRole('button', { name: 'Отклонить заказ' }).click();
    expect((await declined).status()).toBe(204);
    await expect(director.getByText('Заказ отклонён.', { exact: true })).toBeVisible();
    await expect(order).toHaveCount(0);
  } finally {
    await Promise.all([agent.close(), otherCompany.close()]);
  }
});

test('условия сохраняются для того же ИНН и очищаются при переходе к заказу другой компании', async ({ page: agent }) => {
  const subject = await prepareOrder(agent);
  const item = agent.getByRole('textbox', { name: 'Предмет заказа' });
  const price = agent.getByRole('textbox', { name: 'Стоимость заказа' });
  const contribution = agent.getByRole('textbox', { name: 'Собственные средства' });
  const editInn = agent.getByRole('button', { name: 'Изменить ИНН' });
  const save = agent.getByRole('button', { name: 'Сохранить заказ для директора' });

  await editInn.click();
  await openTermsFor(agent, companyInn);
  await expect(item).toHaveValue(subject);
  await expect(price).toHaveValue('1800000,75');
  await expect(contribution).toHaveValue('300000,50');
  await expect(save).toBeEnabled();

  await editInn.click();
  await openTermsFor(agent, '019910010109');
  await expect(item).toHaveValue('');
  await expect(price).toHaveValue('');
  await expect(contribution).toHaveValue('0');
  await expect(save).toBeDisabled();
});

test('закупщик выбирает позиции у агента, директор принимает в банке тот же состав и взнос', async ({ page: director, browser }) => {
  const agent = await browser.newPage();
  try {
    await agent.goto(clientUrl + '/sales/login');
    await agent.getByRole('button', { name: /Анна Орлова/ }).click();
    await agent.getByRole('radio', { name: 'Закупщик', exact: true }).check();
    await openTermsFor(agent, companyInn);
    await agent.getByRole('combobox', { name: 'Состав заказа' }).selectOption('catalog');
    await agent.getByRole('group', { name: 'Модуль автоматической подачи' }).getByRole('combobox').click();
    await agent.getByRole('option', { name: '1 шт.', exact: true }).click();
    await agent.getByRole('textbox', { name: 'Собственные средства' }).fill('2000000');
    await agent.getByRole('combobox', { name: 'Срок кредита' }).selectOption('60');
    const save = agent.waitForResponse(r => r.request().method() === 'POST' && r.url().endsWith('/sales/in-person-drafts'));
    await agent.getByRole('button', { name: 'Сохранить заказ для директора' }).click();
    const response = await save;
    expect(response.ok()).toBeTruthy();
    const { id, purchaseOrder } = await response.json();
    expect(purchaseOrder).toMatchObject({ price: 22_000_000, ownContribution: 2_000_000,
      items: [{ sku: 'CNC_BASE', quantity: 1 }, { sku: 'FEEDER', quantity: 1 }] });

    const orders = await openPossibleOrders(director, /Профиль-М/);
    const index = orders.findIndex(item => item.id === id);
    expect(index).toBeGreaterThanOrEqual(0);
    const order = director.locator('ul.referral-list > li').nth(index);
    const lines = order.getByRole('list', { name: 'Согласованные позиции' });
    await expect(lines).toContainText('Станок с ЧПУ и обязательная установка');
    await expect(lines).toContainText('Модуль автоматической подачи');
    const linked = director.waitForResponse(r => r.request().method() === 'GET' && /\/client\/applications\/[^/]+\/order$/.test(r.url()));
    await order.getByRole('button', { name: 'Продолжить оформление' }).click();
    const linkedResponse = await linked;
    expect(linkedResponse.ok()).toBeTruthy();
    expect(await linkedResponse.json()).toMatchObject({ order: { id, totalRub: 22_000_000, items: purchaseOrder.items, hasInvitation: false }, ownFundsRub: 2_000_000 });
    await expect(director.getByRole('textbox', { name: 'Сумма', exact: true })).toHaveValue(/^20\s*000\s*000$/);
  } finally {
    await agent.close();
  }
});
