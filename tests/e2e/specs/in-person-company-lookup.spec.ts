import { expect, test, type Page, type Route } from '../fixtures';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
const lookupPath = '**/api/v1/sales/company-lookup?*';
const company = {
  inn: '0199100220', kind: 'UL', ogrn: '1200110002740', active: true,
  name: 'ООО «Учебная мастерская»',
};
const entrepreneur = {
  inn: '019910010109', kind: 'IP', ogrn: '323011000002711', active: true,
  name: 'ИП Анна Примерова',
};

async function openMeeting(page: Page) {
  await page.goto(clientUrl + '/sales/login');
  await page.getByRole('button', { name: /Анна Орлова/ }).click();
  return {
    inn: page.getByRole('textbox', { name: 'ИНН организации или ИП' }),
    next: page.getByRole('button', { name: 'Перейти к условиям' }),
    card: page.getByRole('region', { name: 'Сведения о бизнесе' }),
  };
}

test('агент исправляет отсутствующий в реестре ИНН и продолжает с найденной компанией', async ({ page }) => {
  await page.route(lookupPath, route => {
    const requested = new URL(route.request().url()).searchParams.get('inn');
    return requested === entrepreneur.inn ? route.fulfill({ json: entrepreneur }) : route.fulfill({
      status: 422, json: { code: 'REGISTRY_NOT_FOUND', message: 'ИНН не найден в реестре' },
    });
  });
  const { inn, next, card } = await openMeeting(page);
  await inn.fill(company.inn);
  await expect(page.getByText('Бизнес с таким ИНН не найден', { exact: true })).toBeVisible();
  await expect(next).toBeDisabled();
  await inn.fill(entrepreneur.inn);
  await expect(card).toContainText(entrepreneur.name);
  await expect(next).toBeEnabled();
});

test('реестр временно недоступен: повтор для того же ИНН возвращает карточку', async ({ page }) => {
  const requested: string[] = [];
  await page.route(lookupPath, route => {
    requested.push(new URL(route.request().url()).searchParams.toString());
    if (requested.length === 1) return route.fulfill({
      status: 503, json: { code: 'REGISTRY_UNAVAILABLE', message: 'Реестр временно недоступен' },
    });
    return route.fulfill({ json: company });
  });
  const { inn, next, card } = await openMeeting(page);
  await inn.fill(company.inn);
  await expect(page.getByText('Не удалось получить сведения о бизнесе', { exact: true })).toBeVisible();
  await expect(next).toBeDisabled();
  await page.getByRole('button', { name: 'Повторить поиск' }).click();
  await expect(card).toContainText(company.name);
  await expect(next).toBeEnabled();
  expect(requested).toEqual(['inn=' + company.inn, 'inn=' + company.inn]);
});

test('действующий статус не подтверждён: сведения видны, переход к условиям заблокирован', async ({ page }) => {
  await page.route(lookupPath, route => route.fulfill({ json: { ...company, active: false } }));
  const { inn, card, next } = await openMeeting(page);
  await inn.fill(company.inn);
  await expect(card).toContainText(company.name);
  await expect(page.getByText('Действующий статус не подтверждён', { exact: true })).toBeVisible();
  await expect(next).toBeDisabled();
});

test('для заказа достаточно ИНН действующей компании без сведений о представителе', async ({ page }) => {
  await page.route(lookupPath, route => route.fulfill({ json: company }));
  const { inn, card, next } = await openMeeting(page);
  const form = page.locator('.agent-meeting form');
  await expect(form.locator('input, select, textarea')).toHaveCount(1);
  await expect(next).toBeDisabled();
  await inn.fill(company.inn);
  await expect(card).toContainText(company.name);
  await expect(form.locator('input, select, textarea')).toHaveCount(1);
  await expect(next).toBeEnabled();
  await next.click();
  await expect(page.getByRole('textbox', { name: 'Предмет заказа' })).toBeVisible();
});

test('при несовпадении ИНН в ответе перейти к заказу можно только после успешного повтора', async ({ page }) => {
  let wrongInn = true;
  await page.route(lookupPath, route => route.fulfill({ json: wrongInn ? entrepreneur : company }));
  const { inn, card, next } = await openMeeting(page);
  await inn.fill(company.inn);
  await expect(card).toContainText('Не удалось получить сведения о бизнесе');
  await expect(card).not.toContainText(entrepreneur.name);
  await expect(next).toBeDisabled();
  wrongInn = false;
  await card.getByRole('button', { name: 'Повторить поиск' }).click();
  await expect(card).toContainText(company.name);
  await expect(next).toBeEnabled();
});

test('карточка очной встречи расположена по центру на компьютере и телефоне', async ({ page }) => {
  await openMeeting(page);
  const panel = page.locator('.agent-meeting');
  for (const width of [1440, 360]) {
    await page.setViewportSize({ width, height: 900 });
    const { left, right, viewport } = await panel.evaluate(el => ({
      left: el.getBoundingClientRect().left, right: el.getBoundingClientRect().right,
      viewport: document.documentElement.clientWidth,
    }));
    expect(left).toBeGreaterThan(0);
    expect(Math.abs(left - (viewport - right))).toBeLessThanOrEqual(1);
  }
});

test('запоздалый ответ на предыдущий ИНН не меняет выбранный бизнес', async ({ page }) => {
  let delayed: Route | undefined;
  await page.route(lookupPath, route => {
    const inn = new URL(route.request().url()).searchParams.get('inn');
    if (inn === company.inn) {
      delayed = route;
      return;
    }
    expect(inn).toBe(entrepreneur.inn);
    return route.fulfill({ json: entrepreneur });
  });
  const { inn, card, next } = await openMeeting(page);
  await inn.fill(company.inn);
  await expect.poll(() => Boolean(delayed)).toBe(true);
  // Браузер вправе отменить первый запрос ещё до прихода запоздалого ответа.
  const finished = Promise.race([
    page.waitForEvent('requestfinished', request => request === delayed!.request()),
    page.waitForEvent('requestfailed', request => request === delayed!.request()),
  ]);
  await inn.fill(entrepreneur.inn);
  await expect(card).toContainText(entrepreneur.name);
  await delayed!.fulfill({ json: company });
  await finished;
  await expect(card).toContainText(entrepreneur.name);
  await expect(card).not.toContainText(company.name);
  await expect(next).toBeEnabled();
});

test('при сохранении бизнес утратил действующий статус: компанию проверяют снова, условия заказа сохранены', async ({ page }) => {
  let active = true;
  await page.route(lookupPath, route => route.fulfill({ json: { ...company, active } }));
  await page.route('**/api/v1/sales/in-person-drafts', route => {
    if (route.request().method() !== 'POST') return route.continue();
    active = false;
    return route.fulfill({ status: 422, json: { code: 'COMPANY_NOT_ACTIVE', message: 'Действующий статус не подтверждён' } });
  });
  const { inn, next, card } = await openMeeting(page);
  await inn.fill(company.inn);
  await next.click();
  await page.getByLabel('Кредитный продукт', { exact: true }).click();
  await page.getByRole('option', { name: 'Экспресс-кредит', exact: true }).click();
  await page.getByLabel('Цель кредита', { exact: true }).click();
  await page.getByRole('option', { name: 'Пополнить оборотные средства', exact: true }).click();
  const item = page.getByRole('textbox', { name: 'Предмет заказа' });
  await item.fill('Покупка сырья');
  await page.getByRole('textbox', { name: 'Стоимость заказа' }).fill('1200000');
  await page.getByRole('textbox', { name: 'Собственные средства' }).fill('200000');
  await page.getByLabel('Срок кредита', { exact: true }).click();
  await page.getByRole('option', { name: '24 месяца', exact: true }).click();
  const save = page.getByRole('button', { name: 'Сохранить заказ для компании' });
  await save.click();
  await expect(save).toBeDisabled();
  await page.getByRole('button', { name: 'Изменить ИНН' }).click();
  await expect(card).toContainText('Действующий статус не подтверждён');
  await expect(next).toBeDisabled();
  active = true;
  await inn.fill('');
  await inn.fill(company.inn);
  await next.click();
  await expect(item).toHaveValue('Покупка сырья');
  await expect(save).toBeEnabled();
});
