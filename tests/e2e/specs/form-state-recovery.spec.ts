import { expect, test, type Page } from '../fixtures';

const client = process.env.CLIENT_URL ?? 'http://localhost:3000';
const bank = process.env.BANK_URL ?? 'http://localhost:3001';
test.setTimeout(60_000);
test.use({ actionTimeout: 15_000 });

const user = { id: 'recovery-client', login: 'recovery', fullName: 'Иван Иванов', position: 'Директор',
  phone: '+79002533443', email: 'old@example.test', role: 'CLIENT', companyId: 'company-1', companyName: 'ООО Проверка' };
const company = { id: 'company-1', displayName: 'ООО Проверка', shortName: 'Проверка', fullName: 'ООО Проверка',
  inn: '0199100998', kind: 'UL', kindTitle: 'Юридическое лицо', registeredAt: '2020-01-01', businessAgeMonths: 60,
  founders: [], extraActivities: [], source: { register: 'ЕГРЮЛ', available: true, syncedAt: '2026-01-01T00:00:00Z' } };
const product = { code: 'INVESTMENT', name: 'Инвестиционный', minAmount: 100_000, maxAmount: 30_000_000,
  minTermMonths: 6, maxTermMonths: 60, termOptions: [12, 24, 36, 60], collateral: 'NONE', guaranteeRequired: false,
  purposes: [{ code: 'EQUIPMENT', title: 'Оборудование' }] };

function applicationResponse(version: number, description = '') {
  return {
    details: { identity: { id: 'recovery-app', number: 'КЗ-1', status: 'DRAFT', statusTitle: 'Черновик' },
      form: { amount: 1_000_000, termMonths: 24, purposeDescription: description, bkiConsent: false, form: {} },
      lifecycle: { stage: { title: 'Черновик' }, progress: [], version, canEdit: true, canCancel: true } },
    terms: { product, purpose: product.purposes[0], requiredDocuments: [], estimate: null },
    credit: { review: { decision: null, infoRequest: null }, offer: null, contract: null }, documents: [], timeline: [],
  };
}

async function session(page: Page, employee = false) {
  await page.addInitScript(({ user, employee }) => {
    if (sessionStorage.getItem('test-seeded')) return;
    sessionStorage.setItem('test-seeded', 'true');
    sessionStorage.setItem(employee ? 'sc-bank-session' : 'sc-client-session', JSON.stringify({
      accessToken: 'test-session', expiresAt: new Date(Date.now() + 3_600_000).toISOString(),
      user: employee ? { ...user, id: 'recovery-bank', role: 'UNDERWRITER' } : user,
    }));
  }, { user, employee });
}

async function mockApi(page: Page) {
  await page.route('**/api/v1/**', async route => {
    const path = new URL(route.request().url()).pathname;
    const body = path === '/api/v1/auth/me' ? user
      : path === '/api/v1/client/company' ? company
      : path === '/api/v1/products' ? [product]
      : path === '/api/v1/products/purposes' ? product.purposes
      : path === '/api/v1/products/input-options' ? { minAmount: 100_000, maxAmount: 30_000_000, minTermMonths: 6, maxTermMonths: 60, termOptions: [12, 24, 36, 60] }
      : path.endsWith('/order') ? null : [];
    await route.fulfill({ json: body });
  });
}

const drafts = (page: Page) => page.evaluate(() => Object.entries(sessionStorage).filter(([key]) => key.startsWith('sc-form-draft:')));

test('регистрация: Назад и reload сохраняют текст, исключают пароль, файл и согласия', async ({ page }) => {
  await mockApi(page);
  await page.route('**/auth/registration/company?*', route => route.fulfill({ json: {
    ...company, name: company.fullName, active: true, alreadyRegistered: false, positions: ['Директор', 'Бухгалтер'], headName: 'ИВАНОВ ИВАН',
  } }));
  await page.goto(`${client}/register`);
  await page.getByLabel('ИНН организации или ИП', { exact: true }).fill(company.inn);
  await page.getByRole('button', { name: 'Найти', exact: true }).click();
  await page.getByLabel('Фамилия', { exact: true }).fill('Петров');
  await page.getByLabel('Email', { exact: true }).fill('draft@example.test');
  await page.getByRole('combobox').click();
  await page.getByRole('option', { name: 'Другое', exact: true }).click();
  await page.getByLabel('Укажите должность', { exact: true }).fill('Начальник отдела');
  await page.getByLabel('Пароль', { exact: true }).fill('Secret1234');
  await page.getByLabel('Повторите пароль', { exact: true }).fill('Secret1234');
  await page.getByRole('checkbox').first().press('Space');
  await page.locator('input[type=file]').setInputFiles({ name: 'passport.png', mimeType: 'image/png', buffer: Buffer.from('test') });
  expect(JSON.stringify(await drafts(page))).not.toContain('Secret1234');
  expect(JSON.stringify(await drafts(page))).not.toContain('passport.png');
  await page.getByRole('link', { name: 'Войти', exact: true }).last().click();
  await page.goBack();
  await expect(page.getByLabel('Фамилия', { exact: true })).toHaveValue('Петров');
  await expect(page.getByLabel('Укажите должность', { exact: true })).toHaveValue('Начальник отдела');
  await page.reload();
  await expect(page.getByLabel('Email', { exact: true })).toHaveValue('draft@example.test');
  await expect(page.getByLabel('Пароль', { exact: true })).toHaveValue('');
  await expect(page.getByRole('checkbox').first()).not.toBeChecked();
  expect(await page.locator('input[type=file]').evaluate((input: HTMLInputElement) => input.files?.length)).toBe(0);
});

test('несохранённый профиль переживает возврат и reload, очищается после сохранения и выхода', async ({ page }) => {
  await session(page);
  await mockApi(page);
  let currentUser = { ...user };
  await page.route('**/auth/me', route => route.fulfill({ json: currentUser }));
  await page.goto(`${client}/profile`);
  await page.getByLabel('Фамилия, имя и отчество', { exact: true }).fill('Петров Пётр');
  await page.getByLabel('Название бизнеса', { exact: true }).fill('Черновик компании');
  await page.getByRole('link', { name: 'Компания', exact: true }).first().click();
  await page.goBack();
  await expect(page.getByLabel('Фамилия, имя и отчество', { exact: true })).toHaveValue('Петров Пётр');
  await expect(page.getByLabel('Название бизнеса', { exact: true })).toHaveValue('Черновик компании');
  currentUser = { ...user, email: 'fresh@example.test' };
  await page.reload();
  await expect(page.getByLabel('Фамилия, имя и отчество', { exact: true })).toHaveValue('Петров Пётр');
  await expect(page.getByLabel('Email', { exact: true })).toHaveValue('fresh@example.test');
  await page.route('**/auth/profile', route => route.fulfill({ json: {
    accessToken: 'test-session', expiresAt: new Date(Date.now() + 3_600_000).toISOString(), user: { ...user, fullName: 'Петров Пётр' },
  } }));
  await page.getByRole('button', { name: 'Сохранить изменения', exact: true }).click();
  await expect(page.getByText('Изменения сохранены', { exact: true })).toBeVisible();
  expect((await drafts(page)).some(([key]) => key.endsWith(':profile'))).toBe(false);
  await page.getByRole('button', { name: /Выйти/ }).click();
  await expect(page.getByLabel('Логин', { exact: true })).toBeVisible();
  expect(await drafts(page)).toEqual([]);
});

test('оба кабинета восстанавливают логин после reload, пароль остаётся пустым', async ({ page }) => {
  for (const origin of [client, bank]) {
    await mockApi(page);
    await page.goto(`${origin}/login`);
    await page.getByLabel('Логин', { exact: true }).fill('typed-login');
    await page.getByLabel('Пароль', { exact: true }).fill('Secret1234');
    await page.reload();
    await expect(page.getByLabel('Логин', { exact: true })).toHaveValue('typed-login');
    await expect(page.getByLabel('Пароль', { exact: true })).toHaveValue('');
    expect(JSON.stringify(await drafts(page))).not.toContain('Secret1234');
  }
});

test('заявка восстанавливает неотправленный патч, сохраняет версию и явно разрешает конфликт', async ({ page }) => {
  await session(page);
  await mockApi(page);
  let version = 1;
  let description = '';
  let fail = true;
  const received: { version: string | undefined; body: Record<string, unknown> }[] = [];
  await page.route('**/client/applications/recovery-app', async route => {
    if (route.request().method() === 'PATCH') {
      const body = route.request().postDataJSON();
      received.push({ version: route.request().headers()['if-match'], body });
      if (fail) return route.fulfill({ status: 503, json: { code: 'SAVE_UNAVAILABLE', message: 'Временная ошибка сохранения' } });
      description = body.purposeDescription ?? description;
      version++;
    }
    await route.fulfill({ json: applicationResponse(version, description) });
  });
  await page.goto(`${client}/applications/recovery-app`);
  const input = page.getByRole('textbox', { name: 'Задача своими словами (необязательно)', exact: true });
  await input.fill('Новый станок для цеха');
  // Reload before the 700 ms autosave debounce also has to preserve the edit.
  await page.reload();
  await expect(input).toHaveValue('Новый станок для цеха');
  await expect(page.getByText('Черновик не сохранился', { exact: true })).toBeVisible();
  await page.reload();
  await expect(input).toHaveValue('Новый станок для цеха');
  await expect(page.getByText('Черновик не сохранился', { exact: true })).toBeVisible();
  version = 2;
  await page.reload();
  await expect(input).toHaveValue('Новый станок для цеха');
  const count = received.length;
  await expect(page.getByRole('button', { name: 'Сохранить мои изменения', exact: true })).toBeVisible();
  // A restored stale patch must wait for confirmation rather than overwrite remote edits.
  await page.waitForTimeout(900);
  expect(received).toHaveLength(count);
  fail = false;
  await page.getByRole('button', { name: 'Сохранить мои изменения', exact: true }).click();
  await expect(page.getByText('Черновик не сохранился', { exact: true })).toBeHidden();
  expect(received.at(-1)).toMatchObject({ version: '2', body: { purposeDescription: 'Новый станок для цеха' } });
  expect((await drafts(page)).some(([key]) => key.includes('application%3Arecovery-app'))).toBe(false);
});

test('хранилище может быть отключено: поля регистрации продолжают работать', async ({ page }) => {
  await page.addInitScript(() => {
    Storage.prototype.getItem = () => { throw new DOMException('Disabled', 'SecurityError'); };
    Storage.prototype.setItem = () => { throw new DOMException('Full', 'QuotaExceededError'); };
  });
  await mockApi(page);
  await page.goto(`${client}/register`);
  await page.getByLabel('ИНН организации или ИП', { exact: true }).fill(company.inn);
  await expect(page.getByLabel('ИНН организации или ИП', { exact: true })).toHaveValue(company.inn);
  await expect(page.getByRole('button', { name: 'Найти', exact: true })).toBeEnabled();
});

test('корзина сохраняется при возврате назад и сбрасывается после создания заказа', async ({ page }) => {
  await mockApi(page);
  await page.route('**/public/shop/catalog', route => route.fulfill({ json: {
    merchantName: 'Поставщик', items: [{ sku: 'CNC_BASE', name: 'Станок', unitPriceRub: 1_000_000 }],
  } }));
  await page.route('**/public/shop/orders', route => route.fulfill({ json: { token: 'created-order' } }));
  await page.goto(`${client}/shop`);
  await page.goto(`${client}/shop/checkout`);
  const quantity = page.getByLabel('Количество: Станок', { exact: true });
  await quantity.selectOption('3');
  await page.goBack();
  await page.goForward();
  await expect(quantity).toHaveValue('3');
  await page.reload();
  await expect(quantity).toHaveValue('3');
  await page.getByRole('button', { name: 'Перейти к заказу', exact: true }).click();
  await expect(page).toHaveURL(/orders\/created-order$/);
  expect((await drafts(page)).some(([key]) => key.includes('order-cart'))).toBe(false);
});

test('сотрудник: причины отказа сохраняются отдельно для каждой регистрации', async ({ page }) => {
  await session(page, true);
  await mockApi(page);
  await page.route('**/auth/me', route => route.fulfill({ json: { ...user, id: 'recovery-bank', role: 'UNDERWRITER' } }));
  let items = ['first', 'second'].map(id => ({ id, companyName: 'Компания ' + id, applicantName: 'Иванов',
    companyKind: 'Юридическое лицо', inn: company.inn, phone: user.phone, email: user.email, position: user.position, submittedAt: '2026-01-01T00:00:00Z', hasSeparatePassportPages: false }));
  await page.route('**/bank/registration-requests', route => route.fulfill({ json: items }));
  await page.route('**/bank/registration-requests/*/passport/*', route => route.fulfill({
    contentType: 'image/png', body: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+j9z0AAAAASUVORK5CYII=', 'base64'),
  }));
  await page.route('**/bank/registration-requests/*/decision', async route => {
    const id = new URL(route.request().url()).pathname.split('/').at(-2);
    items = items.filter(item => item.id !== id);
    await route.fulfill({ json: {} });
  });
  await page.goto(`${bank}/registration-requests`);
  await page.getByRole('button', { name: 'Отклонить', exact: true }).click();
  await page.getByPlaceholder('Что нужно исправить заявителю').fill('Проверьте фамилию');
  await page.getByRole('button', { name: /Компания second/ }).click();
  await page.getByRole('button', { name: 'Отклонить', exact: true }).click();
  await expect(page.getByPlaceholder('Что нужно исправить заявителю')).toHaveValue('');
  await page.getByPlaceholder('Что нужно исправить заявителю').fill('Нужен новый документ');
  await page.getByRole('button', { name: /Компания first/ }).click();
  await page.getByRole('button', { name: 'Отклонить', exact: true }).click();
  await expect(page.getByPlaceholder('Что нужно исправить заявителю')).toHaveValue('Проверьте фамилию');
  await page.reload();
  await page.getByRole('button', { name: 'Отклонить', exact: true }).click();
  await expect(page.getByPlaceholder('Что нужно исправить заявителю')).toHaveValue('Проверьте фамилию');
  await page.getByRole('button', { name: 'Подтвердить отказ', exact: true }).click();
  await expect(page.getByRole('button', { name: /Компания first/ })).toHaveCount(0);
  expect((await drafts(page)).some(([key]) => key.includes('registration-review%3Afirst'))).toBe(false);
});


test('перезагрузка во время PATCH сохраняет отправленные и более новые правки вместе', async ({ page }) => {
  await session(page);
  await mockApi(page);
  let releaseFirst = () => {};
  const held = new Promise<void>(resolve => { releaseFirst = resolve; });
  let patches = 0;
  await page.route('**/client/applications/recovery-app', async route => {
    if (route.request().method() !== 'PATCH') return route.fulfill({ json: applicationResponse(1) });
    patches++;
    if (patches === 1) await held;
    try {
      await route.fulfill({ status: 503, json: { code: 'SAVE_UNAVAILABLE', message: 'Временная ошибка сохранения' } });
    } catch { /* The reload may have already cancelled the old document's request. */ }
  });
  try {
    await page.goto(`${client}/applications/recovery-app`);
    const description = page.getByRole('textbox', { name: 'Задача своими словами (необязательно)', exact: true });
    const amount = page.getByRole('textbox', { name: 'Сумма', exact: true });
    const saving = page.waitForRequest(request => request.method() === 'PATCH');
    await description.fill('Правки в отправленном запросе');
    await saving;
    await amount.fill('2500000');
    const backup = (await drafts(page)).find(([key]) => key.includes('application%3Arecovery-app'));
    expect(JSON.parse(backup?.[1] ?? '{}').data.patch).toMatchObject({
      purposeDescription: 'Правки в отправленном запросе', amount: 2_500_000,
    });
    await page.reload();
    await expect(description).toHaveValue('Правки в отправленном запросе');
    await expect(amount).toHaveValue(/2\s*500\s*000/);
    releaseFirst();
    await expect(page.getByText('Черновик не сохранился', { exact: true })).toBeVisible();
  } finally { releaseFirst(); }
});
