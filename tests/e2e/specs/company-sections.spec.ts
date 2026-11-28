import { expect, test } from '../fixtures';

const CLIENT_URL = process.env.CLIENT_URL ?? 'http://localhost:3000';

for (const state of ['active', 'registered', 'closed'] as const) {
  test(`регистрация показывает сведения и доступность подключения: ${state}`, async ({ page }) => {
    await page.route('**/api/v1/auth/registration/company?*', route => route.fulfill({ json: {
      inn: '7701234560', kind: 'UL', kindTitle: 'Юридическое лицо', name: 'ООО «Проверка компании»',
      ogrn: '1027700000000', kpp: '770101001', registeredAt: '2020-01-01', active: state !== 'closed',
      statusTitle: state === 'closed' ? 'Ликвидирована' : 'Действует', address: 'Москва',
      headName: 'ИВАНОВ ИВАН ИВАНОВИЧ', headTitle: 'Генеральный директор', mainActivity: 'Торговля',
      alreadyRegistered: state === 'registered', positions: ['Генеральный директор', 'Бухгалтер'],
    } }));
    await page.goto(`${CLIENT_URL}/register`);
    await page.getByRole('textbox', { name: 'ИНН организации или ИП', exact: true }).fill('7701234560');
    await page.getByRole('button', { name: 'Найти', exact: true }).click();
    await expect(page.getByText('ООО «Проверка компании»', { exact: true })).toBeVisible();
    await expect(page.getByText('1027700000000', { exact: true })).toBeVisible();
    if (state === 'active') {
      await expect(page.getByRole('textbox', { name: 'Фамилия', exact: true })).toHaveValue('Иванов');
      await expect(page.getByRole('button', { name: 'Зарегистрироваться в SigmaBank', exact: true })).toBeVisible();
    } else {
      await expect(page.getByRole('button', { name: 'Зарегистрироваться в SigmaBank', exact: true })).toBeHidden();
      await expect(page.getByText(state === 'registered' ? 'Компания уже подключена к кабинету' : 'Компания не действует', { exact: true })).toBeVisible();
    }
    await page.getByRole('textbox', { name: 'ИНН организации или ИП', exact: true }).fill('7701234561');
    await expect(page.getByText('ООО «Проверка компании»', { exact: true })).toBeHidden();
    await expect(page.getByRole('button', { name: 'Зарегистрироваться в SigmaBank', exact: true })).toBeHidden();
  });
}

test('сведения компании доступны на главной и в полном разделе после обновления', async ({ page }) => {
  await page.goto(`${CLIENT_URL}/login`);
  await page.getByRole('button', { name: /Профиль-М/ }).click();
  await expect(page.getByRole('heading', { name: 'Мои заявки', exact: true })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Компания', exact: true })).toBeVisible();
  await page.getByRole('link', { name: 'Подробнее', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Регистрация', exact: true })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Руководство и собственники', exact: true })).toBeVisible();
  await page.getByRole('button', { name: /^Обновить из/ }).click();
  await expect(page.getByRole('heading', { name: 'Виды деятельности (ОКВЭД 2)', exact: true })).toBeVisible();
});
