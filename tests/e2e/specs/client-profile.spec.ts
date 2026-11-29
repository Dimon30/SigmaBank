import { expect, test } from '../fixtures';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';
test.setTimeout(60_000);

test('регистрация: другая должность, маска мобильного и одно фото разворота', async ({ page }) => {
  await page.route('**/api/v1/auth/registration/company?*', route => route.fulfill({ json: {
    inn: '0199100998', kind: 'UL', kindTitle: 'Юридическое лицо', name: 'ООО «Проверка»', ogrn: '1027700000000',
    kpp: '770101001', registeredAt: '2020-01-01', active: true, statusTitle: 'Действующая', address: 'Москва',
    headName: 'ИВАНОВ ИВАН ИВАНОВИЧ', headTitle: 'Генеральный директор', mainActivity: 'Торговля',
    alreadyRegistered: false, positions: ['Генеральный директор', 'Бухгалтер'],
  } }));
  await page.goto(`${clientUrl}/register`);
  await page.getByLabel('ИНН организации или ИП', { exact: true }).fill('0199100998');
  await page.getByRole('button', { name: 'Найти', exact: true }).click();
  await page.getByRole('combobox').click();
  await page.getByRole('option', { name: 'Другое', exact: true }).click();
  await page.getByLabel('Укажите должность', { exact: true }).fill('Руководитель отдела закупок');
  const phone = page.getByLabel('Мобильный телефон', { exact: true });
  await expect(phone).toHaveValue('+7');
  await phone.click();
  await phone.press('End');
  await phone.pressSequentially('9002533443');
  await expect(phone).toHaveValue('+7 (900) 253-34-43');
  await phone.fill('8 (912) 345-67-89');
  await expect(phone).toHaveValue('+7 (912) 345-67-89');
  await phone.fill('');
  await expect(phone).toHaveValue('+7');
  await phone.press('Backspace');
  await expect(phone).toHaveValue('+7');
  await phone.press('End');
  await phone.pressSequentially('900');
  await phone.press('End');
  await phone.press('Backspace');
  await expect(phone).toHaveValue('+7 (90');
  await expect(page.locator('input[type="file"]')).toHaveCount(1);
  await expect(page.getByText('Разворот паспорта — страницы 2 и 3', { exact: true })).toBeVisible();
  await expect(page.getByText(/удал[её]н|удаляются/i)).toHaveCount(0);
});

test('профиль: данные компании сохраняются после перезагрузки и обновления реестра', async ({ page, request }) => {
  const login = await request.post(`${clientUrl}/api/v1/auth/demo-login`, { data: { login: 'demo-metal' } });
  const session = await login.json() as { accessToken: string };
  const headers = { Authorization: `Bearer ${session.accessToken}` };
  const original = await (await request.get(`${clientUrl}/api/v1/client/company`, { headers })).json();
  const keys = ['brand', 'contactPhone', 'contactEmail', 'website', 'actualAddress', 'description'] as const;
  const restore = Object.fromEntries(keys.map(key => [key, original[key] ?? '']));
  try {
    await page.goto(`${clientUrl}/login`);
    await page.getByRole('button', { name: /Профиль-М/ }).click();
    await expect(page.getByRole('heading', { name: 'Мои заявки', exact: true })).toBeVisible();
    await page.goto(`${clientUrl}/profile`);
    await expect(page.getByRole('heading', { name: 'Информация о компании', exact: true })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Реквизиты компании', exact: true })).toBeVisible();
    await page.getByLabel('Название бизнеса', { exact: true }).fill('Мастерская — проверка профиля');
    await page.getByLabel('Телефон компании', { exact: true }).fill('+7 (495) 123-45-67');
    await page.getByLabel('Email компании', { exact: true }).fill('office@metal.example');
    await page.getByLabel('Сайт компании', { exact: true }).fill('https://metal.example');
    await page.getByLabel('Фактический адрес', { exact: true }).fill('Москва, Производственная улица, 1');
    await page.getByLabel('О компании', { exact: true }).fill('Изготовление деталей и обработка металла');
    await page.getByRole('button', { name: 'Сохранить данные компании', exact: true }).click();
    await expect(page.getByText('Данные компании сохранены', { exact: true })).toBeVisible();
    await page.reload();
    await expect(page.getByLabel('Название бизнеса', { exact: true })).toHaveValue('Мастерская — проверка профиля');
    await expect(page.getByLabel('О компании', { exact: true })).toHaveValue('Изготовление деталей и обработка металла');
    await page.getByRole('button', { name: 'Обновить из реестра', exact: true }).click();
    await expect(page.getByLabel('Фактический адрес', { exact: true })).toHaveValue('Москва, Производственная улица, 1');
    await page.getByLabel('Email компании', { exact: true }).fill('invalid');
    await page.getByRole('button', { name: 'Сохранить данные компании', exact: true }).click();
    await expect(page.getByText('Проверьте email компании', { exact: true })).toBeVisible();
  } finally {
    const response = await request.put(`${clientUrl}/api/v1/client/company`, { headers, data: restore });
    expect(response.ok()).toBeTruthy();
  }
});
