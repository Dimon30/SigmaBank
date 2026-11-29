import { expect, test, type Page } from '@playwright/test';

const url = process.env.CLIENT_URL ?? 'http://localhost:3000';
const user = { id: 'sales-dashboard-agent', login: 'dashboard-agent', role: 'SALES_AGENT', fullName: 'Анна Орлова',
  position: null, companyId: null, companyName: null, phone: null, email: null };
const stages = ['INVITED', 'EXPIRED', 'DRAFT', 'IN_PROGRESS', 'ACTION_REQUIRED', 'APPROVED', 'SIGNED', 'ISSUED', 'CLOSED'];
const items = stages.map((stage, i) => ({ id: `a000000${i}-0000-4000-8000-000000000000`, stage, program: 'EXTERNAL',
  createdAt: '2026-11-20T10:00:00Z', expiresAt: '2026-12-20T10:00:00Z',
  rewardRatePercent: 0.5, rewardCapRub: 100000, rewardStatus: i === 6 || i === 7 ? 'ACCRUED' : i === 8 ? 'CANCELLED' : 'PENDING',
  rewardRub: i === 6 ? 100000 : i === 7 ? 25000.55 : null, orderPaid: i === 7 || i === 8 }));
const portfolio = { program: 'EXTERNAL', rewardRatePercent: 0.5, rewardCapRub: 100000, items };
const financedOrder = { id: items[7]!.id, number: 'ЗК-00042', source: 'AGENT', merchantName: 'Станки',
  items: [{ sku: 'CNC_BASE', name: 'Токарный станок', quantity: 1, unitPriceRub: 5000000, totalRub: 5000000 }],
  totalRub: 5000000, expiresAt: '2026-12-20T10:00:00Z', paymentStatus: 'PAID',
  paymentReference: 'test', paymentAccount: '', paymentBic: '', paymentBank: '' };
const orders = [
  financedOrder,
  { ...financedOrder, source: 'SHOP', id: items[8]!.id, number: 'ЗК-00002', expiresAt: '2024-05-01T10:00:00Z' },
  { ...financedOrder, source: 'SHOP', id: items[3]!.id, number: 'ЗК-00043', paymentStatus: 'AWAITING_PAYMENT' },
];

const dealCount = (page: Page) => page.getByRole('region', { name: 'Мои сделки', exact: true })
  .getByRole('status').filter({ hasText: 'Найдено:' });

async function openDashboard(page: Page, mode: 'populated' | 'empty' | 'orders-error' | 'portfolio-error' | 'in-person' = 'populated') {
  await page.addInitScript((user) => sessionStorage.setItem('sc-client-session', JSON.stringify({
    user, accessToken: 'dashboard-test-token', expiresAt: '2099-01-01T00:00:00Z',
  })), user);
  await page.route('**/api/v1/**', async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/v1/auth/me') return route.fulfill({ json: user });
    if (path === '/api/v1/products') return route.fulfill({ json: [] });
    if (path === '/api/v1/sales/in-person-drafts') {
      const draft = { id: items[2]!.id, status: 'ACCEPTED', inn: '0199100220', createdAt: '2026-11-20T10:00:00Z',
        productCode: 'EXPRESS', purpose: 'WORKING_CAPITAL', amount: 500000, termMonths: 12, description: 'Покупка двигателя' };
      return route.fulfill({ json: mode === 'in-person' ? [draft] : [] });
    }
    if (path === '/api/v1/sales/referrals') {
      if (mode === 'portfolio-error') return route.fulfill({ status: 503, json: { message: 'Сервис временно недоступен' } });
      return route.fulfill({ json: { ...portfolio, items: mode === 'empty' ? [] : items } });
    }
    if (path === '/api/v1/sales/orders') {
      if (mode === 'orders-error') return route.fulfill({ status: 503, json: { message: 'Сервис временно недоступен' } });
      return route.fulfill({ json: mode === 'empty' ? [] : orders });
    }
    if (path === '/api/v1/public/shop/catalog') return route.fulfill({ json: {
      merchantName: 'Станки', items: [{ sku: 'CNC_BASE', name: 'Токарный станок', unitPriceRub: 5000000 }],
    } });
    return route.fulfill({ json: {} });
  });
  await page.goto(url + '/sales');
}

test('финансовая сводка, фильтры и поиск считают сделки без дублей заказов', async ({ page }, testInfo) => {
  await openDashboard(page);
  await expect(page.getByRole('region', { name: 'Начислено вознаграждений' })).toContainText(/125\s000,55\s₽/);
  await expect(page.getByRole('region', { name: 'Активные заявки', exact: true })).toContainText('4');
  await expect(page.getByRole('region', { name: 'Оплаченные заказы', exact: true }).locator('strong')).toHaveText('2');
  await expect(page.getByText('Оплачены без заявки', { exact: true })).toHaveCount(0);
  await expect(page.getByRole('region', { name: 'Конверсия в договор', exact: true })).toContainText('22,2');
  await expect(dealCount(page)).toContainText('Найдено: 9');
  const invite = page.getByRole('listitem').filter({ hasText: 'Сделка № A0000007' });
  await expect(invite).toHaveCount(0);
  await page.screenshot({ path: testInfo.outputPath('desktop.png'), fullPage: true, animations: 'disabled' });

  await page.getByRole('button', { name: 'Показать оплаченные заказы' }).click();
  await expect(page.getByLabel('Показать', { exact: true })).toHaveValue('PAID');
  await expect(dealCount(page)).toContainText('Найдено: 2');
  const closedOrder = page.getByRole('listitem').filter({ hasText: 'ЗК-00002' });
  await expect(closedOrder).toContainText('Заявка закрыта');
  await expect(closedOrder).toContainText('Начисление отменено');
  await expect(page.getByRole('listitem').filter({ hasText: 'ЗК-00042' })).toContainText('Кредит выдан');
  await expect(page.getByRole('listitem').filter({ hasText: 'ЗК-00043' })).toHaveCount(0);
  await page.getByLabel('Показать', { exact: true }).selectOption('ACTIVE');
  await expect(dealCount(page)).toContainText('Найдено: 4');
  await expect(page.getByRole('listitem').filter({ hasText: 'ЗК-00043' })).toContainText('Заявка на рассмотрении');
  await page.getByRole('button', { name: 'Посмотреть сделки' }).click();
  await expect(page.getByLabel('Показать', { exact: true })).toHaveValue('ACCRUED');
  await expect(dealCount(page)).toContainText('Найдено: 2');
  await page.getByLabel('Поиск по сделкам').fill('токарный');
  await expect(dealCount(page)).toContainText('Найдено: 1');
  await expect(page.getByRole('listitem').filter({ hasText: 'ЗК-00042' })).toBeVisible();
  await page.getByRole('button', { name: 'Сбросить' }).click();
  await page.getByRole('button', { name: /Ожидают ответа клиента: 1/ }).click();
  await expect(dealCount(page)).toContainText('Найдено: 1');
  await expect(page.getByRole('listitem').filter({ hasText: 'A0000004' })).toBeVisible();
  await page.getByRole('button', { name: 'Сбросить' }).click();
  await page.getByText('Все начисления', { exact: false }).click();
  const ledger = page.locator('.sales-rewards');
  await expect(ledger.getByRole('listitem')).toHaveCount(2);
  await expect(ledger).toContainText(/25\s000,55\s₽/);
  await expect(page.getByText('Нет данных о выплатах')).toBeVisible();
});

test('мобильный экран и тёмная тема сохраняют доступность управления и не выходят за ширину', async ({ page }, testInfo) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await openDashboard(page);
  await expect(page.getByRole('region', { name: 'Начислено вознаграждений' })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await page.getByRole('link', { name: 'Мои сделки', exact: true }).click();
  const dealsHeading = page.getByRole('heading', { name: 'Мои сделки', exact: true });
  await expect(dealsHeading).toBeInViewport();
  await expect(dealsHeading).toBeFocused();
  await expect(page).toHaveURL(url + '/sales');
  await page.screenshot({ path: testInfo.outputPath('mobile.png'), fullPage: true, animations: 'disabled' });
  await page.getByRole('button', { name: 'Включить тёмную тему' }).click();
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  await page.screenshot({ path: testInfo.outputPath('mobile-dark.png'), fullPage: true, animations: 'disabled' });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('пустой портфель показывает нулевое начисление и поясняет первые шаги', async ({ page }) => {
  await openDashboard(page, 'empty');
  await expect(page.getByRole('region', { name: 'Начислено вознаграждений' })).toContainText(/0\s₽/);
  await expect(page.getByRole('region', { name: 'Оплаченные заказы' }).locator('strong')).toHaveText('0');
  await expect(page.getByRole('region', { name: 'Конверсия в договор', exact: true })).toContainText('—');
  await expect(page.getByRole('link', { name: 'Начать очную встречу' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Другие сделки' })).toHaveCount(0);
  await page.getByRole('link', { name: 'Заказы магазина', exact: true }).click();
  await expect(page.getByText(/Заказ появляется здесь, когда покупатель создаёт по нему кредитную заявку/)).toBeVisible();
  await expect(page.getByText('Заказов нет.', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Подтвердить получение оплаты' })).toHaveCount(0);
});

test('сбой заказов не скрывает начисления и другие сделки', async ({ page }) => {
  await openDashboard(page, 'orders-error');
  await expect(page.getByText('Не удалось обновить заказы', { exact: true })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Начислено вознаграждений' })).toContainText(/125\s000,55\s₽/);
  await expect(dealCount(page)).toContainText('Найдено: 9 · заказы пока недоступны');
  await page.getByRole('button', { name: 'Показать оплаченные заказы' }).click();
  await expect(dealCount(page)).toContainText('Найдено: 2 · заказы пока недоступны');
  const paidDeal = page.getByRole('listitem').filter({ hasText: 'A0000008' });
  await expect(paidDeal).toContainText('Заказ оплачен');
  await expect(paidDeal).toContainText('Заявка закрыта');
});

test('сбой портфеля не подменяет финансовую сводку нулями', async ({ page }) => {
  await openDashboard(page, 'portfolio-error');
  await expect(page.getByText('Не удалось обновить результаты.', { exact: false })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Начислено вознаграждений' })).toHaveCount(0);
  await expect(page.getByRole('listitem').filter({ hasText: 'ЗК-00042' })).toBeVisible();
});

test('принятый очный черновик учитывается один раз и доступен по ИНН на сводке', async ({ page }) => {
  await openDashboard(page, 'in-person');
  await expect(dealCount(page)).toContainText('Найдено: 9');
  await expect(page.getByRole('listitem').filter({ hasText: 'Черновик № A0000002' })).toContainText('Покупка двигателя');
  await expect(page.getByRole('listitem').filter({ hasText: 'Сделка № A0000002' })).toHaveCount(0);
  await page.getByLabel('Поиск по сделкам').fill('0199100220');
  await expect(dealCount(page)).toContainText('Найдено: 1');
  await expect(page.getByRole('listitem').filter({ hasText: 'Черновик № A0000002' })).toBeVisible();
  await page.getByRole('button', { name: 'Показать оплаченные заказы' }).click();
  await expect(dealCount(page)).toContainText('Найдено: 2');
  await expect(page.getByRole('listitem').filter({ hasText: 'Черновик № A0000002' })).toHaveCount(0);
});

test('старый адрес приглашений открывает сводку, а создание приглашения недоступно во всех разделах', async ({ page }) => {
  await openDashboard(page);
  await page.goto(url + '/sales?section=invitations');
  await expect(page).toHaveURL(url + '/sales');
  await expect(page.getByRole('link', { name: 'Обзор результатов' })).toHaveAttribute('aria-current', 'page');
  const nav = page.getByRole('navigation', { name: 'Разделы кабинета агента' });
  for (const section of ['Обзор результатов', 'Очная встреча', 'Очные черновики', 'Заказы магазина']) {
    await nav.getByRole('link', { name: section, exact: true }).click();
    await expect(nav.getByRole('link', { name: section, exact: true })).toHaveAttribute('aria-current', 'page');
    await expect(nav.getByRole('link', { name: 'Приглашения', exact: true })).toHaveCount(0);
    await expect(page.getByRole('link', { name: 'Пригласить клиента' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Создать приглашение' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /ссылк/i })).toHaveCount(0);
    await expect(page.getByRole('textbox', { name: /ссылк/i })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /создать заказ/i })).toHaveCount(0);
    await expect(page.getByRole('link', { name: /создать заказ/i })).toHaveCount(0);
    await expect(page.getByRole('heading', { name: 'Новый заказ магазина' })).toHaveCount(0);
    await expect(page.getByRole('link', { name: /ссылк/i })).toHaveCount(0);
  }
  await page.getByRole('link', { name: 'Открыть витрину', exact: true }).click();
  await expect(page).toHaveURL(url + '/shop');
  await expect(page.getByRole('link', { name: 'Выбрать комплектацию', exact: true })).toBeVisible();
});
