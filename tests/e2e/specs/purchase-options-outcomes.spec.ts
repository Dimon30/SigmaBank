import { randomUUID } from 'node:crypto';
import { expect, test, type Page } from '../fixtures';
import { openDecisionForm } from './underwriting';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
const bankUrl = process.env.BANK_URL ?? 'http://localhost:3001';

async function openSubmittedApplication(page: Page, withOrder = true) {
  await page.goto(clientUrl + '/login');
  const auth = page.waitForResponse(response => response.url().endsWith('/auth/demo-login') && response.request().method() === 'POST');
  await page.getByRole('button', { name: /Профиль-М/ }).click();
  const { accessToken } = await (await auth).json();
  const headers = { Authorization: 'Bearer ' + accessToken };
  const api = clientUrl + '/api/v1';
  let applicationId: string;
  let orderNumber: string | undefined;
  if (withOrder) {
    const cart = await page.request.post(api + '/public/shop/orders', {
      headers: { 'Idempotency-Key': randomUUID() },
      data: { items: [{ sku: 'CNC_BASE', quantity: 1 }, { sku: 'FEEDER', quantity: 1 }] },
    });
    await expect(cart).toBeOK();
    const { token, order } = await cart.json();
    const draft = await page.request.post(api + '/client/referrals/accept', {
      headers, data: { token, ownFundsRub: 2_000_000, termMonths: 60 },
    });
    await expect(draft).toBeOK();
    applicationId = (await draft.json()).applicationId;
    orderNumber = order.number;
  } else {
    const draft = await page.request.post(api + '/client/applications', {
      headers, data: { productCode: 'INVESTMENT', amount: 20_000_000, termMonths: 60, purpose: 'EQUIPMENT' },
    });
    await expect(draft).toBeOK();
    applicationId = (await draft.json()).details.identity.id;
  }
  const path = api + '/client/applications/' + applicationId;
  const details = await page.request.get(path, { headers });
  await expect(details).toBeOK();
  const { details: { lifecycle: { version } } } = await details.json();
  const saved = await page.request.patch(path, {
    headers: { ...headers, 'If-Match': String(version) },
    data: { bkiConsent: true, form: {
      finance: { annualRevenue: 86_400_000, netProfit: 7_400_000, monthlyLoanPayments: 405_000 },
      collateral: { type: 'EQUIPMENT', value: 22_000_000 }, confirmations: { dataAccurate: true },
    } },
  });
  await expect(saved).toBeOK();
  if (withOrder) {
    const sample = await page.request.get(api + '/client/demo-documents/TEST_REVENUE?format=pdf', { headers });
    await expect(sample).toBeOK();
    await expect(await page.request.post(path + '/documents', {
      headers,
      multipart: { file: { name: 'revenue.pdf', mimeType: 'application/pdf', buffer: await sample.body() } },
    })).toBeOK();
  }
  await expect(await page.request.post(path + '/submit', {
    headers: { ...headers, 'Idempotency-Key': randomUUID() },
  })).toBeOK();
  const applicationUrl = clientUrl + '/applications/' + applicationId;
  await page.goto(applicationUrl);
  await expect(page.getByRole('heading', { name: 'Специалист банка рассматривает заявку' })).toBeVisible({ timeout: 60_000 });
  return { applicationId, applicationUrl, orderNumber };
}

async function decide(bank: Page, applicationId: string, approvePart: boolean) {
  await bank.goto(bankUrl + '/login');
  await bank.getByRole('button', { name: /Аналитикова Мария Викторовна/ }).click();
  await bank.waitForURL(url => url.pathname !== '/login');
  await bank.goto(bankUrl + '/applications/' + applicationId);
  await openDecisionForm(bank);
  const outcome = approvePart ? 'Одобрить на других условиях' : 'Отказать';
  await bank.getByRole('radio', { name: outcome, exact: true }).click();
  if (approvePart) await bank.getByRole('textbox', { name: 'Сумма, ₽', exact: true }).fill('15000000');
  const reason = approvePart ? 'Сумма финансирования ограничена 15 млн рублей.' : 'Банк не подтвердил достаточность выручки.';
  await bank.getByLabel('Объяснение для клиента', { exact: true }).fill(reason);
  await bank.getByRole('button', { name: 'Принять решение', exact: true }).click();
  return reason;
}

test('банк одобрил часть суммы — клиент открывает чат и выбирает комплектацию на экране решения', async ({ page, browser }) => {
  const app = await openSubmittedApplication(page);
  const bank = await browser.newPage();
  try {
    const reason = await decide(bank, app.applicationId, true);
    await expect(page.getByText(reason, { exact: true }).first()).toBeVisible();
    const accept = page.getByRole('button', { name: 'Принять предложение', exact: true });
    const decision = page.locator('section.sc-card').filter({ has: accept });
    const kits = decision.getByRole('region', { name: 'Комплектации заказа' });
    const offers = kits.getByRole('article');
    await expect(offers).toHaveCount(2);
    const core = offers.filter({ hasText: /17\s000\s000/ });
    await expect(core).toContainText(/2\s000\s000/);
    await expect(offers.filter({ hasText: /22\s000\s000/ })).toContainText(/7\s000\s000/);
    await expect(kits.locator('xpath=following::*[self::h2 or self::h3][normalize-space()="Документы"]')).toBeVisible();
    await kits.getByRole('button', { name: 'Подобрать с интеллектуальным помощником' }).click();
    const chat = kits.getByRole('region', { name: 'Интеллектуальный помощник' });
    await expect(chat.getByRole('textbox')).toBeVisible();
    await chat.getByRole('button', { name: 'Закрыть чат' }).click();
    await core.getByRole('button', { name: 'Выбрать', exact: true }).click();
    await expect(kits.getByRole('region', { name: 'Подтверждение комплектации' })).toContainText(/2\s000\s000/);
    await kits.getByRole('button', { name: 'Подтвердить комплектацию' }).click();
    await expect(kits.getByText('Выбранная комплектация', { exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Принять предложение', exact: true })).toBeVisible();
    await expect(page).toHaveURL(app.applicationUrl);
  } finally {
    await bank.close();
  }
});

test('полный отказ — клиент сравнивает покупку за свои в заявке и возвращается к исходному счёту', async ({ page, browser }) => {
  const app = await openSubmittedApplication(page);
  const bank = await browser.newPage();
  try {
    const reason = await decide(bank, app.applicationId, false);
    await expect(page.getByRole('heading', { name: 'Сейчас банк не может выдать кредит' })).toBeVisible();
    await expect(page.getByText(reason, { exact: true }).first()).toBeVisible();
    const decision = page.locator('section.sc-card').filter({ has: page.getByRole('heading', { name: 'Сейчас банк не может выдать кредит' }) });
    const kits = decision.getByRole('region', { name: 'Покупка за свои средства' });
    await expect(kits).toBeVisible();
    await expect(kits.locator('xpath=following::*[self::h2 or self::h3][normalize-space()="Документы"]')).toBeVisible();
    const cards = kits.getByRole('article');
    await expect(cards).toHaveCount(2);
    await expect(cards.filter({ hasText: /17\s000\s000/ })).toContainText(/не хватает\s+15\s000\s000/i);
    await expect(cards.filter({ hasText: /22\s000\s000/ })).toContainText(/не хватает\s+20\s000\s000/i);
    await expect(kits.getByRole('button', { name: /выбрать|подтвердить комплектацию/i })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /принять предложение|подписать договор/i })).toHaveCount(0);
    await kits.getByRole('button', { name: 'Подобрать с интеллектуальным помощником' }).click();
    const chat = kits.getByRole('region', { name: 'Интеллектуальный помощник' });
    const priority = 'Могу вложить своих до двух миллионов';
    await chat.getByRole('textbox').fill(priority);
    await chat.getByRole('button', { name: 'Отправить сообщение' }).click();
    await expect(chat.getByRole('list', { name: 'История переписки' })).toContainText(priority);
    await expect(page).toHaveURL(app.applicationUrl);
    await page.reload();
    await expect(page.getByRole('heading', { name: 'Сейчас банк не может выдать кредит' })).toBeVisible();
    await kits.getByRole('button', { name: 'Подобрать с интеллектуальным помощником' }).click();
    await expect(chat.getByRole('list', { name: 'История переписки' })).toContainText(priority);
    await page.getByRole('link', { name: 'Вернуться к заказу ' + app.orderNumber + ' для оплаты своими средствами', exact: true }).click();
    await expect(page.getByRole('heading', { name: 'Счёт на оплату' })).toBeVisible();
    await expect(page.getByText(/Сумма к оплате по счёту/).locator('..')).toContainText(/22\s000\s000/);
  } finally {
    await bank.close();
  }
});

test('для отказа по заявке без заказа доступен подбор другого продукта', async ({ page, browser }) => {
  const app = await openSubmittedApplication(page, false);
  const bank = await browser.newPage();
  try {
    const reason = await decide(bank, app.applicationId, false);
    await expect(page.getByRole('heading', { name: 'Сейчас банк не может выдать кредит' })).toBeVisible();
    await expect(page.getByText(reason, { exact: true }).first()).toBeVisible();
    await expect(page.getByRole('region', { name: /Комплектации заказа|Покупка за свои средства/ })).toHaveCount(0);
    await page.getByRole('button', { name: 'Подобрать другой продукт', exact: true }).click();
    await expect(page).toHaveURL(clientUrl + '/credit');
  } finally {
    await bank.close();
  }
});
