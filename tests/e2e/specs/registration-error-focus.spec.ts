import { expect, test } from '../fixtures';

const client = process.env.CLIENT_URL ?? 'http://localhost:3000';
const inn = '0199525842';

test.use({ viewport: { width: 390, height: 844 } });

test('регистрация прокручивает к первой ошибке только после отправки', async ({ page }) => {
  await page.route('**/auth/registration/company?*', route => route.fulfill({ json: {
    inn, kind: 'UL', kindTitle: 'Организация', name: 'Тестовая компания', ogrn: '1234567890123',
    active: true, registeredAt: '2020-01-01', statusTitle: 'Действует',
    positions: ['Директор'], alreadyRegistered: false,
  } }));
  let fields = ['authorityConfirmed', 'email', 'lastName'];
  await page.route('**/auth/register', route => route.fulfill({ status: 422, json: {
    code: 'VALIDATION_ERROR', message: 'Проверьте поля',
    details: fields.map(field => ({ field, message: 'Исправьте значение' })),
  } }));

  await page.goto(client + '/register');
  const taxId = page.getByLabel('ИНН организации или ИП');
  await taxId.fill(inn);
  await taxId.press('Enter');
  const lastName = page.getByLabel('Фамилия', { exact: true });
  await expect(lastName).toBeVisible();
  await expect(taxId).toBeFocused();

  const passport = page.locator('input[type=file]');
  await passport.setInputFiles({ name: 'spread.png', mimeType: 'image/png', buffer: Buffer.from('test') });
  const submit = page.getByRole('button', { name: 'Отправить заявку на проверку' });
  const repeat = page.getByLabel('Повторите пароль', { exact: true });
  await page.getByLabel('Пароль', { exact: true }).fill('Exampl3Test');
  await submit.click();
  await expect(repeat).toBeFocused();
  await expect(repeat).toBeInViewport();
  await repeat.fill('Exampl3Test');

  await submit.click();
  await expect(lastName).toBeFocused();
  await expect(lastName).toBeInViewport();
  await lastName.fill('Иванов');
  await expect(lastName).toBeFocused();

  fields = ['passportSpread'];
  await submit.click();
  await expect(passport).toBeFocused();
  await expect(passport).toBeInViewport();

  fields = ['position'];
  await submit.click();
  const position = page.getByRole('combobox');
  await expect(position.locator(':focus')).toHaveCount(1);
  await expect(position).toBeInViewport();

  fields = ['personalDataConsent'];
  await submit.click();
  const consent = page.getByRole('checkbox', { name: /Даю согласие/ });
  await expect(consent).toBeFocused();
  await expect(consent.locator('..')).toBeInViewport();
});
