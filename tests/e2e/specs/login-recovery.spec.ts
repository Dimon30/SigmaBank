import { expect, test } from '../fixtures';

for (const [name, origin, login, destination] of [
  ['клиент', process.env.CLIENT_URL ?? 'http://localhost:3000', 'demo-coffee', 'navigation'],
  ['сотрудник', process.env.BANK_URL ?? 'http://localhost:3001', 'analyst', 'queue'],
]) {
  test(`${name}: ошибка пароля сохраняет логин и повторный вход работает после перезагрузки`, async ({ page }) => {
    await page.goto(`${origin}/login`);
    await page.getByRole('textbox', { name: 'Логин', exact: true }).fill(login);
    await page.getByLabel('Пароль', { exact: true }).fill('wrong-password');
    await page.getByRole('button', { name: 'Войти', exact: true }).click();
    await expect(page.getByText('Не удалось войти', { exact: true })).toBeVisible();
    await expect(page.getByRole('textbox', { name: 'Логин', exact: true })).toHaveValue(login);
    await page.getByLabel('Пароль', { exact: true }).fill('demo1234');
    await page.getByRole('button', { name: 'Войти', exact: true }).click();
    const ready = destination === 'navigation'
      ? page.getByRole('navigation', { name: 'Основная навигация' })
      : page.getByRole('heading', { name: 'Очередь заявок', exact: true });
    await expect(ready).toBeVisible();
    await expect(page.getByText('Не удалось войти', { exact: true })).toBeHidden();
    await page.reload();
    await expect(ready).toBeVisible();
  });
}
