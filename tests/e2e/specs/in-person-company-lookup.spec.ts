import { expect, test, type Page, type Route } from '../fixtures';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
const lookupPath = '**/api/v1/sales/company-lookup?*';
const company = {
  inn: '0199100220', kind: 'UL', ogrn: '1200110002740', active: true,
  name: 'ООО «Учебная мастерская»', representativeName: 'Александр Тестов',
};
const entrepreneur = {
  inn: '019910010109', kind: 'IP', ogrn: '323011000002711', active: true,
  name: 'ИП Анна Примерова', representativeName: 'Анна Примерова',
};

async function openMeeting(page: Page) {
  await page.goto(clientUrl + '/sales/login');
  await page.getByRole('button', { name: /Анна Орлова/ }).click();
  return {
    inn: page.getByRole('textbox', { name: 'ИНН организации или ИП' }),
    passport: page.getByRole('checkbox', { name: 'ФИО в паспорте совпадает с ФИО из реестра' }),
    next: page.getByRole('button', { name: 'Перейти к условиям' }),
    card: page.getByRole('region', { name: 'Сведения о бизнесе' }),
  };
}

test('реестр не нашёл ИНН: агент видит причину и не может продолжить', async ({ page }) => {
  await page.route(lookupPath, route => route.fulfill({
    status: 422, json: { code: 'REGISTRY_NOT_FOUND', message: 'ИНН не найден в реестре' },
  }));
  const { inn, passport, next } = await openMeeting(page);
  await inn.fill(company.inn);
  await expect(page.getByText('Бизнес с таким ИНН не найден', { exact: true })).toBeVisible();
  await expect(passport).toBeDisabled();
  await expect(next).toBeDisabled();
});

test('реестр временно недоступен: повтор для того же ИНН возвращает карточку', async ({ page }) => {
  const requested: URLSearchParams[] = [];
  await page.route(lookupPath, route => {
    requested.push(new URL(route.request().url()).searchParams);
    if (requested.length === 1) return route.fulfill({
      status: 503, json: { code: 'REGISTRY_UNAVAILABLE', message: 'Реестр временно недоступен' },
    });
    return route.fulfill({ json: company });
  });
  const { inn, passport, next, card } = await openMeeting(page);
  await inn.fill(company.inn);
  await expect(page.getByText('Не удалось получить сведения о бизнесе', { exact: true })).toBeVisible();
  await expect(passport).toBeDisabled();
  await expect(next).toBeDisabled();
  await page.getByRole('button', { name: 'Повторить поиск' }).click();
  await expect(card).toContainText(company.name);
  await expect(card).toContainText(company.representativeName);
  await expect(passport).not.toBeChecked();
  await expect(next).toBeDisabled();
  await passport.check();
  await expect(next).toBeEnabled();
  expect(requested.map(params => params.get('inn'))).toEqual([company.inn, company.inn]);
  expect(requested.map(params => params.get('refreshRepresentative'))).toEqual([null, null]);
});

test('действующий статус не подтверждён: сведения видны, сверка паспорта и переход к условиям заблокированы', async ({ page }) => {
  await page.route(lookupPath, route => route.fulfill({ json: { ...company, active: false } }));
  const { inn, card, passport, next } = await openMeeting(page);
  await inn.fill(company.inn);
  await expect(card).toContainText(company.name);
  await expect(page.getByText('Действующий статус не подтверждён', { exact: true })).toBeVisible();
  await expect(passport).toBeDisabled();
  await expect(next).toBeDisabled();
});

test('агент обновляет неполную карточку по тому же ИНН и вручную подтверждает появившееся ФИО', async ({ page }) => {
  const requested: URLSearchParams[] = [];
  await page.route(lookupPath, route => {
    requested.push(new URL(route.request().url()).searchParams);
    return route.fulfill({ json: requested.length === 1 ? { ...company, representativeName: null } : company });
  });
  const { inn, card, passport, next } = await openMeeting(page);
  await inn.fill(company.inn);
  await expect(card).toContainText(company.name);
  await expect(card).toContainText('ФИО в реестре не указано');
  await expect(passport).toBeDisabled();
  await expect(next).toBeDisabled();
  await card.getByRole('button', { name: 'Обновить сведения по ИНН' }).click();
  await expect(card).toContainText(company.representativeName);
  await expect(passport).toBeEnabled();
  await expect(passport).not.toBeChecked();
  await expect(next).toBeDisabled();
  await page.getByText('ФИО в паспорте совпадает с ФИО из реестра', { exact: true }).click();
  await expect(passport).toBeChecked();
  await expect(next).toBeEnabled();
  expect(requested.map(params => params.get('inn'))).toEqual([company.inn, company.inn]);
  expect(requested.map(params => params.get('refreshRepresentative'))).toEqual([null, 'true']);
});

test('возврат к очной встрече сохраняет отметку только для того же представителя', async ({ page }) => {
  let representativeName = company.representativeName;
  await page.route(lookupPath, route => route.fulfill({ json: { ...company, representativeName } }));
  const { inn, card, passport, next } = await openMeeting(page);
  await inn.fill(company.inn);
  await passport.check();
  const returnToMeeting = async () => {
    await page.getByRole('link', { name: 'Очные черновики', exact: true }).click();
    const reloaded = page.waitForResponse(r => new URL(r.url()).pathname === '/api/v1/sales/company-lookup');
    await page.getByRole('link', { name: 'Очная встреча', exact: true }).click();
    await reloaded;
    await expect(card).toContainText(representativeName);
  };
  await returnToMeeting();
  await expect(passport).toBeChecked();
  await expect(next).toBeEnabled();
  representativeName = 'Марина Тестова';
  await returnToMeeting();
  await expect(passport).not.toBeChecked();
  await expect(next).toBeDisabled();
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

test('запоздалый ответ на предыдущий ИНН не меняет выбранный бизнес и сверку паспорта', async ({ page }) => {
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
  const { inn, card, passport, next } = await openMeeting(page);
  await inn.fill(company.inn);
  await expect.poll(() => Boolean(delayed)).toBe(true);
  // Браузер вправе отменить первый запрос ещё до прихода запоздалого ответа.
  const finished = Promise.race([
    page.waitForEvent('requestfinished', request => request === delayed!.request()),
    page.waitForEvent('requestfailed', request => request === delayed!.request()),
  ]);
  await inn.fill(entrepreneur.inn);
  await expect(card).toContainText(entrepreneur.name);
  await passport.check();
  await delayed!.fulfill({ json: company });
  await finished;
  await expect(card).toContainText(entrepreneur.name);
  await expect(card).not.toContainText(company.name);
  await expect(passport).toBeChecked();
  await expect(next).toBeEnabled();
});

test('при сохранении бизнес утратил действующий статус: нужна повторная сверка, условия сохранены', async ({ page }) => {
  let active = true;
  await page.route(lookupPath, route => route.fulfill({ json: { ...company, active } }));
  await page.route('**/api/v1/sales/in-person-drafts', route => {
    if (route.request().method() !== 'POST') return route.continue();
    active = false;
    return route.fulfill({ status: 422, json: { code: 'COMPANY_NOT_ACTIVE', message: 'Действующий статус не подтверждён' } });
  });
  const { inn, passport, next, card } = await openMeeting(page);
  await inn.fill(company.inn);
  await passport.check();
  await next.click();
  await page.getByLabel('Кредитный продукт', { exact: true }).click();
  await page.getByRole('option', { name: 'Экспресс-кредит', exact: true }).click();
  await page.getByLabel('Цель кредита', { exact: true }).click();
  await page.getByRole('option', { name: 'Пополнить оборотные средства', exact: true }).click();
  await page.getByRole('textbox', { name: 'Сумма кредита' }).fill('1000000');
  await page.getByLabel('Срок кредита', { exact: true }).click();
  await page.getByRole('option', { name: '24 месяца', exact: true }).click();
  const description = page.getByRole('textbox', { name: 'Описание покупки или задачи' });
  await description.fill('Покупка сырья');
  const save = page.getByRole('button', { name: 'Создать очный черновик' });
  await save.click();
  await expect(save).toBeDisabled();
  await page.getByRole('button', { name: 'Изменить ИНН' }).click();
  await expect(card).toContainText('Действующий статус не подтверждён');
  await expect(passport).toBeDisabled();
  active = true;
  await inn.fill('');
  await inn.fill(company.inn);
  await passport.check();
  await next.click();
  await expect(description).toHaveValue('Покупка сырья');
  await expect(save).toBeEnabled();
});
