import { expect, test, type Page } from '../fixtures';
import { registerTestCompany } from './registration';
import { openDecisionForm } from './underwriting';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
const bankUrl = process.env.BANK_URL ?? 'http://localhost:3001';
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true });
const field = (page: Page, name: string) => page.getByRole('textbox', { name, exact: true });

const baseQuantity = (page: Page) => page.getByRole('combobox', { name: 'Количество: Станок с ЧПУ и обязательная установка', exact: true });
const feederQuantity = (page: Page) => page.getByRole('combobox', { name: 'Количество: Модуль автоматической подачи', exact: true });
const kitTotal = (page: Page) => page.locator('.order-total').filter({ hasText: 'Стоимость комплекта' });
const shopDeadline = /Условия действительны до\s+\d{1,2}\s+[а-я]+.*\d{1,2}:\d{2}/i;

async function configureFullKit(client: Page) {
  await client.goto(clientUrl + '/shop');
  await client.getByRole('link', { name: 'Выбрать комплектацию', exact: true }).click();
  await expect(client).toHaveURL(clientUrl + '/shop/checkout');
  await feederQuantity(client).selectOption('1');
  await expect(kitTotal(client)).toContainText(/22\s000\s000\s₽/);
}

async function quoteAndLogin(client: Page) {
  await button(client, 'Рассчитать кредит').click();
  const quote = client.waitForResponse(r => r.url().endsWith('/products/INVESTMENT/calculation') &&
    r.request().method() === 'POST' && r.request().postDataJSON().amount === 20_000_000);
  await client.getByLabel('Собственные средства', { exact: true }).fill('2000000');
  const response = await quote;
  expect(response.ok()).toBeTruthy();
  const { monthlyPayment } = await response.json() as { monthlyPayment: number };
  const formatted = new Intl.NumberFormat('ru-RU', { style: 'currency', currency: 'RUB', maximumFractionDigits: 0 }).format(monthlyPayment);
  await expect(client.getByText(formatted, { exact: false }).first()).toBeVisible();
  await client.getByText('Войти в SigmaBank', { exact: true }).click();
  await client.getByRole('button', { name: /Профиль-М/ }).click();
  await expect(button(client, 'Создать заявку по заказу')).toBeEnabled();
}

async function financeOrder(client: Page) {
  await quoteAndLogin(client);
  await button(client, 'Создать заявку по заказу').click();
  await expect(client.getByRole('heading', { name: /^Заявка КЗ-/ })).toBeVisible();
  await expect(field(client, 'Сумма')).toHaveValue(/20\D?000\D?000/);
  const terms = client.locator('section.sc-card').filter({ has: client.getByRole('heading', { name: 'Условия кредита' }) });
  await expect(terms).toContainText('Купить оборудование или транспорт');
  await expect(terms).toContainText('60 месяцев');
}

async function submitInvestment(client: Page) {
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
  await expect(client.getByRole('heading', { name: 'Специалист банка рассматривает заявку' })).toBeVisible({ timeout: 60_000 });
}

async function takeApplication(bank: Page, loanNumber: string) {
  await bank.goto(bankUrl + '/login');
  await bank.getByRole('button', { name: /Аналитикова Мария Викторовна/ }).click();
  await bank.getByRole('row', { name: new RegExp(loanNumber) }).click();
  await openDecisionForm(bank);
}

const shopCatalog = {
  merchantName: 'Станки для бизнеса',
  items: [
    { sku: 'CNC_BASE', name: 'Станок с ЧПУ и обязательная установка', unitPriceRub: 17_000_000 },
    { sku: 'FEEDER', name: 'Модуль автоматической подачи', unitPriceRub: 5_000_000 },
  ],
};

test.describe('История комплектации магазина', () => {
  test.beforeEach(async ({ page }) => {
    await page.route('**/api/v1/**', route => route.fulfill({ status: 404 }));
    await page.route('**/api/v1/public/shop/catalog', route => route.fulfill({ json: shopCatalog }));
  });

  test('кнопка Назад и перезагрузка восстанавливают 44 млн, новый переход с витрины начинает с 17 млн', async ({ page }) => {
    const configure = page.getByRole('link', { name: 'Выбрать комплектацию', exact: true });
    const base = baseQuantity(page);
    const feeder = feederQuantity(page);
    let creates = 0;
    await page.route('**/api/v1/public/shop/orders', route => {
      if (route.request().method() === 'POST') creates++;
      return route.fulfill({ status: 503 });
    });

    await page.goto(clientUrl + '/shop');
    await configure.click();
    await base.selectOption('2');
    await feeder.selectOption('2');
    await expect(kitTotal(page)).toContainText(/44\s000\s000\s₽/);
    await page.getByRole('link', { name: 'Вернуться к товару', exact: true }).click();
    await expect(page).toHaveURL(clientUrl + '/shop');
    await expect(configure).toBeVisible();
    await page.goBack();
    await expect(kitTotal(page)).toContainText(/44\s000\s000\s₽/);
    await page.reload();
    await expect(kitTotal(page)).toContainText(/44\s000\s000\s₽/);
    await expect(base).toHaveValue('2');
    await expect(feeder).toHaveValue('2');

    await page.goForward();
    await expect(page).toHaveURL(clientUrl + '/shop');
    await configure.click();
    await expect(page).toHaveURL(clientUrl + '/shop/checkout');
    await expect(base).toHaveValue('1');
    await expect(feeder).toHaveValue('0');
    await expect(kitTotal(page)).toContainText(/17\s000\s000\s₽/);
    expect(creates).toBe(0);
  });

  test('повтор после ошибки отправляет тот же заказ, возврат из созданного заказа не дублирует запрос', async ({ page }) => {
    const attempts: { key: string | undefined; body: unknown }[] = [];
    const order = {
      id: '00000000-0000-4000-8000-000000000001', number: 'ЗК-00001',
      source: 'SHOP', merchantName: shopCatalog.merchantName,
      items: shopCatalog.items.map(item => ({ ...item, quantity: 2 })), totalRub: 44_000_000,
      expiresAt: '2099-12-31T20:00:00Z', paymentStatus: 'AWAITING_PAYMENT',
      paymentReference: 'Оплата заказа ЗК-00001', paymentAccount: '', paymentBic: '', paymentBank: '',
    };
    await page.route('**/api/v1/public/shop/orders', route => {
      const req = route.request();
      if (req.method() !== 'POST') return route.fulfill({ status: 405 });
      attempts.push({ key: req.headers()['idempotency-key'], body: req.postDataJSON() });
      return attempts.length === 1
        ? route.fulfill({ status: 503, json: { message: 'Заказ временно недоступен' } })
        : route.fulfill({ json: { token: 'shop-history-test', order } });
    });
    await page.route('**/api/v1/public/referrals/preview', route => route.fulfill({ json: { order, agentName: '' } }));

    await page.goto(clientUrl + '/shop/checkout');
    await baseQuantity(page).selectOption('2');
    await feederQuantity(page).selectOption('2');
    expect(attempts).toHaveLength(0);
    const submit = button(page, 'Перейти к заказу');
    await submit.click();
    await expect(page.getByText('Не удалось создать заказ. Попробуйте ещё раз', { exact: true })).toBeVisible();
    await page.reload();
    await expect(kitTotal(page)).toContainText(/44\s000\s000\s₽/);
    expect(attempts).toHaveLength(1);
    await submit.click();
    const heading = page.getByRole('heading', { name: 'Заказ № ЗК-00001', exact: true });
    await expect(heading).toBeVisible();
    expect(attempts).toHaveLength(2);
    expect(attempts[0].key).toBeTruthy();
    expect(attempts[0].body).toEqual({ items: [{ sku: 'CNC_BASE', quantity: 2 }, { sku: 'FEEDER', quantity: 2 }] });
    expect(attempts[1]).toEqual(attempts[0]);

    await page.goBack();
    await expect(submit).toBeVisible();
    await page.goForward();
    await expect(heading).toBeVisible();
    expect(attempts).toHaveLength(2);
  });
});

test('гость осматривает витрину, возвращается к комплектации и оформляет только базовый станок', async ({ page: client }) => {
  let ordersCreated = 0;
  client.on('request', request => {
    if (request.method() === 'POST' && new URL(request.url()).pathname === '/api/v1/public/shop/orders') ordersCreated++;
  });
  await client.goto(clientUrl + '/shop');
  const storefront = client.getByRole('main');
  await expect(storefront).toContainText(/17\s000\s000\s₽/);
  await expect(storefront).toContainText(/5\s000\s000\s₽/);
  const configure = client.getByRole('link', { name: 'Выбрать комплектацию', exact: true });
  await configure.click();
  const feeder = feederQuantity(client);
  await expect(feeder).toHaveValue('0');
  await expect(kitTotal(client)).toContainText(/17\s000\s000\s₽/);
  await feeder.selectOption('1');
  await expect(kitTotal(client)).toContainText(/22\s000\s000\s₽/);
  await feeder.selectOption('0');
  await expect(kitTotal(client)).toContainText(/17\s000\s000\s₽/);
  await client.reload();
  await expect(feeder).toBeVisible();
  await client.getByRole('link', { name: 'Вернуться к товару', exact: true }).click();
  await expect(client).toHaveURL(clientUrl + '/shop');
  await configure.click();
  await expect(feeder).toHaveValue('0');
  await expect(button(client, 'Перейти к заказу')).toBeEnabled();
  expect(ordersCreated).toBe(0);

  await button(client, 'Перейти к заказу').click();
  const summary = client.locator('section').filter({ has: client.getByRole('heading', { name: /^Заказ № / }) });
  await expect(summary).toContainText(shopDeadline);
  await expect(summary).not.toContainText(/приглаш/i);
  await expect(summary).toContainText('Станок с ЧПУ и обязательная установка');
  await expect(summary).not.toContainText('Модуль автоматической подачи');
  await expect(summary).toContainText(/17\s000\s000\s₽/);
  await button(client, 'Рассчитать кредит').click();
  const quote = client.waitForResponse(r => r.url().endsWith('/products/INVESTMENT/calculation') &&
    r.request().method() === 'POST' && r.request().postDataJSON().amount === 15_000_000);
  await client.getByLabel('Собственные средства', { exact: true }).fill('2000000');
  expect((await quote).ok()).toBeTruthy();
  await expect(button(client, 'Войти в SigmaBank')).toBeEnabled();
  expect(ordersCreated).toBe(1);
});

test('заказ магазина → гостевой расчёт и вход → отказ банка → возврат к оплате своими средствами', async ({ page: client, browser }) => {
  test.setTimeout(210_000);
  await configureFullKit(client);
  await button(client, 'Перейти к заказу').click();
  await expect(client).toHaveURL(/\/orders\//);
  const orderUrl = client.url();
  await button(client, 'Оплатить по счёту').click();
  await expect(client.getByRole('heading', { name: 'Счёт на оплату' })).toBeVisible();
  await financeOrder(client);
  const draftUrl = client.url();
  const orderLink = client.getByRole('link', { name: /^Вернуться к заказу/ });
  await expect(orderLink).toBeVisible();
  await client.goto(orderUrl);
  await client.getByRole('link', { name: /Открыть мою заявку/ }).click();
  await expect(client).toHaveURL(draftUrl);
  const loanNumber = (await client.getByRole('heading', { name: /^Заявка КЗ-/ }).innerText()).replace('Заявка ', '');
  await submitInvestment(client);
  const bank = await browser.newPage();
  try {
    await takeApplication(bank, loanNumber);
    await bank.getByRole('radio', { name: 'Отказать' }).click();
    await bank.getByLabel('Объяснение для клиента', { exact: true }).fill('По этому заказу банк не смог подтвердить достаточность выручки.');
    await button(bank, 'Принять решение').click();
    await expect(client.getByRole('heading', { name: 'Сейчас банк не может выдать кредит' })).toBeVisible();
  } finally {
    await bank.close();
  }
  await orderLink.click();
  await expect(client.getByRole('heading', { name: /^Оплата заказа/ })).toBeVisible();
  await expect(client.getByRole('heading', { name: 'Счёт на оплату' })).toBeVisible();
});

test('ручной заказ появляется под своим номером и принимается к оплате без выдачи ссылки', async ({ page: agent }) => {
  await agent.goto(clientUrl + '/sales/login');
  await agent.getByRole('button', { name: /Анна Орлова/ }).click();
  await agent.getByRole('link', { name: 'Заказы магазина', exact: true }).click();
  const moduleQuantity = agent.getByRole('group', { name: 'Модуль автоматической подачи' }).getByRole('combobox');
  await moduleQuantity.click();
  await agent.getByRole('option', { name: 'Не включать' }).click();
  await expect(kitTotal(agent)).toContainText(/17\s000\s000\s₽/);
  const response = agent.waitForResponse(r => r.request().method() === 'POST' && new URL(r.url()).pathname === '/api/v1/sales/orders');
  await button(agent, 'Создать заказ').click();
  const saved = await response;
  expect(saved.ok()).toBeTruthy();
  const data = await saved.json();
  expect(data).toMatchObject({ number: expect.any(String), source: 'AGENT', totalRub: 17_000_000 });
  expect(data).not.toHaveProperty('token');
  await expect(agent.getByText('Заказ № ' + data.number + ' создан', { exact: true })).toBeVisible();
  await expect(agent.getByRole('button', { name: /ссылк/i })).toHaveCount(0);
  await expect(agent.getByRole('textbox', { name: /ссылк/i })).toHaveCount(0);
  const card = agent.getByRole('listitem').filter({ hasText: data.number });
  await expect(card).toContainText('Ожидаем оплату');
  await card.getByRole('button', { name: 'Подтвердить получение оплаты' }).click();
  await card.getByRole('button', { name: 'Оплата получена' }).click();
  await expect(card).toContainText('Оплачен');
  await agent.getByRole('link', { name: 'Обзор результатов', exact: true }).click();
  await button(agent, 'Показать оплаченные заказы').click();
  await agent.getByLabel('Поиск по сделкам').fill(data.number);
  await expect(card).toContainText('Оплачен');
  await expect(card).not.toContainText(/ссылк/i);
});

test('заказ с витрины → предложение банка → выдача и начисление → счёт → получение оплаты', async ({ page: agent, browser }) => {
  test.setTimeout(210_000);
  const buyerContext = await browser.newContext();
  const bankContext = await browser.newContext();
  try {
    await agent.goto(clientUrl + '/sales/login');
    await agent.getByRole('button', { name: /Анна Орлова/ }).click();
    await agent.getByRole('link', { name: 'Заказы магазина', exact: true }).click();
    const client = await buyerContext.newPage();
    await configureFullKit(client);
    await button(client, 'Перейти к заказу').click();
    const orderHeading = client.getByRole('heading', { name: /^Заказ № / });
    const orderNumber = (await orderHeading.innerText()).replace('Заказ № ', '');
    const orderUrl = client.url();
    const summary = client.locator('section').filter({ has: orderHeading });
    await expect(summary).toContainText(shopDeadline);
    await financeOrder(client);
    await client.goto(orderUrl);
    const resume = client.getByRole('link', { name: 'Открыть мою заявку' });
    await expect(resume).toBeVisible();
    await expect(summary).not.toContainText(shopDeadline);
    await resume.click();
    const loanNumber = (await client.getByRole('heading', { name: /^Заявка КЗ-/ }).innerText()).replace('Заявка ', '');
    const orderCard = agent.getByRole('listitem').filter({ hasText: orderNumber });
    await button(agent, 'Обновить').click();
    await expect(orderCard).toContainText('Клиент начал заявку');
    await submitInvestment(client);

    const bank = await bankContext.newPage();
    await takeApplication(bank, loanNumber);
    const decisionMessage = 'Предложенная сумма рассчитана по финансовой отчётности компании.';
    await field(bank, 'Сумма, ₽').fill('15000000');
    await bank.getByLabel('Объяснение для клиента', { exact: true }).fill(decisionMessage);
    await button(bank, 'Принять решение').click();
    await expect(client.getByText(decisionMessage, { exact: true }).first()).toBeVisible();
    await expect(client.getByText(/До полной цены заказа не хватает 5\s000\s000/)).toBeVisible();
    await button(client, 'Принять предложение').click();
    await client.getByLabel('Пароль от кабинета').fill('demo1234');
    await button(client, 'Подписать договор').click();
    await expect(client.getByRole('heading', { name: 'Деньги зачислены на расчётный счёт' })).toBeVisible({ timeout: 60_000 });
    await client.getByRole('link', { name: `Вернуться к заказу ${orderNumber}` }).click();
    await expect(client.getByRole('heading', { name: 'Счёт на оплату' })).toBeVisible();
    await expect(client.getByText('Оплата заказа ' + orderNumber, { exact: true }).first()).toBeVisible();

    await button(agent, 'Обновить').click();
    await expect(orderCard).toContainText('Кредит выдан');
    await expect(orderCard).toContainText(/75\s000\s₽/);
    await expect(orderCard).toContainText(/Ожидаем оплату/);
    await expect(orderCard).not.toContainText(loanNumber);
    await expect(agent.getByText(decisionMessage, { exact: true })).toHaveCount(0);
    await orderCard.getByRole('button', { name: 'Подтвердить получение оплаты' }).click();
    await button(agent, 'Оплата получена').click();
    await expect(orderCard).toContainText(/Оплачен/);
    await button(client, 'Обновить статус оплаты').click();
    await expect(client.getByRole('heading', { name: 'Магазин получил оплату' })).toBeVisible();
    await expect(client.getByRole('button', { name: 'Подтвердить получение оплаты' })).toHaveCount(0);
  } finally {
    await Promise.all([buyerContext.close(), bankContext.close()]);
  }
});

test('оплата покупки своими средствами закрывает расчёт без кредитной заявки и вознаграждения', async ({ page: client, browser }) => {
  await configureFullKit(client);
  await button(client, 'Перейти к заказу').click();
  const number = (await client.getByRole('heading', { name: /^Заказ № / }).innerText()).replace('Заказ № ', '');
  const orderUrl = client.url();
  await quoteAndLogin(client);
  const agent = await browser.newPage();
  try {
    await agent.goto(clientUrl + '/sales/login');
    await agent.getByRole('button', { name: /Анна Орлова/ }).click();
    await agent.getByRole('link', { name: 'Обзор результатов', exact: true }).click();
    const paidCount = agent.getByRole('region', { name: 'Оплаченные заказы', exact: true }).locator('strong');
    const contracts = agent.getByRole('region', { name: 'Заключённые договоры' }).locator('strong');
    const earnings = agent.getByRole('region', { name: 'Начислено вознаграждений' }).locator('strong');
    const paidBefore = Number(await paidCount.innerText());
    const contractsBefore = await contracts.innerText();
    const earningsBefore = await earnings.innerText();
    await agent.getByRole('link', { name: 'Заказы магазина', exact: true }).click();
    const orderCard = agent.getByRole('listitem').filter({ hasText: number });
    await expect(orderCard).toContainText('Заказ создан');
    await expect(orderCard).not.toContainText(/приглаш/i);
    await orderCard.getByRole('button', { name: 'Подтвердить получение оплаты' }).click();
    await button(agent, 'Оплата получена').click();
    await expect(orderCard).toContainText('Кредитная заявка не создавалась');
    await expect(orderCard).toContainText('При прямой оплате комиссия не начисляется');
    await agent.getByRole('link', { name: 'Обзор результатов', exact: true }).click();
    await expect(paidCount).toHaveText(String(paidBefore + 1));
    await expect(contracts).toHaveText(contractsBefore);
    await expect(earnings).toHaveText(earningsBefore);
    await button(agent, 'Показать оплаченные заказы').click();
    await agent.getByLabel('Поиск по сделкам').fill(number);
    await expect(orderCard).toContainText('Оплачен');
    await expect(orderCard).toContainText('Кредитная заявка не создавалась');
    await agent.reload();
    await expect(paidCount).toHaveText(String(paidBefore + 1));
    await agent.getByLabel('Показать', { exact: true }).selectOption('PAID');
    await agent.getByLabel('Поиск по сделкам').fill(number);
    await expect(orderCard).toContainText('Оплачен');
    const submission = button(client, 'Создать заявку по заказу');
    if (await submission.isVisible()) {
      await submission.click();
      await expect(client.getByText(/Магазин уже подтвердил оплату|Магазин получил оплату/).first()).toBeVisible();
    }
    await client.goto(orderUrl);
    await expect(client.getByRole('heading', { name: 'Магазин получил оплату' })).toBeVisible();
    await expect(client.getByText(shopDeadline)).toHaveCount(0);
    await expect(submission).toHaveCount(0);
  } finally {
    await agent.close();
  }
});

test('регистрация из расчёта сохраняет заказ, взнос и выбранный срок', async ({ page: client, request }) => {
  await configureFullKit(client);
  await button(client, 'Перейти к заказу').click();
  const heading = client.getByRole('heading', { name: /^Заказ № / });
  const title = await heading.innerText();
  const orderUrl = client.url();
  await button(client, 'Оплатить по счёту').click();
  await client.context().grantPermissions(['clipboard-read', 'clipboard-write'], { origin: new URL(clientUrl).origin });
  await button(client, 'Скопировать реквизиты').click();
  await expect(client.getByRole('status')).toHaveText('Реквизиты скопированы');
  const copied = await client.evaluate(() => navigator.clipboard.readText());
  expect(copied).toContain('Учебные реквизиты SigmaBank');
  expect(copied).toContain('Назначение платежа: Оплата заказа ' + title.replace('Заказ № ', ''));
  expect(copied).toMatch(/Сумма: 22\s000\s000\s₽/);
  await button(client, 'Рассчитать кредит').click();
  await client.getByLabel('Собственные средства', { exact: true }).fill('3500000');
  await client.getByLabel('Срок кредита', { exact: true }).selectOption('36');
  await button(client, 'Зарегистрироваться в SigmaBank').click();
  await client.reload();
  await registerTestCompany(client, request);

  await expect(client).toHaveURL(orderUrl + '?mode=credit');
  await expect(heading).toHaveText(title);
  await expect(field(client, 'Собственные средства')).toHaveValue(/3\D?500\D?000/);
  await expect(client.getByLabel('Срок кредита', { exact: true })).toHaveValue('36');
  let accepted = 0;
  client.on('request', req => {
    if (req.method() === 'POST' && req.url().endsWith('/client/referrals/accept')) accepted++;
  });
  await button(client, 'Создать заявку по заказу').click();
  await expect(field(client, 'Сумма')).toHaveValue(/18\D?500\D?000/);
  const draftUrl = client.url();
  await client.goto(orderUrl);
  await client.reload();
  const resume = client.getByRole('link', { name: 'Открыть мою заявку' });
  await expect(resume).toBeVisible();
  await expect(client.getByText(shopDeadline)).toHaveCount(0);
  await resume.click();
  await expect(client).toHaveURL(draftUrl);
  expect(accepted).toEqual(1);
});
