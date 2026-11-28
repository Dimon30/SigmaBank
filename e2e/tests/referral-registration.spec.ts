import { randomInt } from 'node:crypto';
import { expect, test, type APIRequestContext } from '@playwright/test';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';

async function unusedCompanyInn(request: APIRequestContext) {
  const weights = [2, 4, 10, 3, 5, 9, 4, 6, 8];
  for (let attempt = 0; attempt < 10; attempt++) {
    const digits = '0199' + String(randomInt(100_000)).padStart(5, '0');
    const checksum = weights.reduce((sum, weight, index) => sum + Number(digits[index]) * weight, 0) % 11 % 10;
    const inn = digits + checksum;
    const response = await request.get(clientUrl + '/api/v1/auth/registration/company', { params: { inn } });
    expect(response.ok()).toBeTruthy();
    const company = await response.json();
    if (company.active && !company.alreadyRegistered) return inn;
  }
  throw new Error('Не найден свободный активный тестовый ИНН с префиксом 0199');
}

test('регистрация из приглашения возвращает к его подтверждению', async ({ page: client, browser, request }) => {
  const agent = await browser.newPage();
  try {
    await agent.goto(clientUrl + '/sales/login');
    await agent.getByRole('button', { name: /Анна Орлова/ }).click();
    await agent.getByRole('button', { name: 'Создать приглашение', exact: true }).click();
    const shareLink = agent.getByRole('textbox', { name: 'Ссылка для клиента' });
    await expect(shareLink).toBeVisible();
    const invitation = await shareLink.inputValue();

    await client.goto(invitation);
    const inviter = client.getByRole('heading', { name: 'Вас приглашает Анна Орлова' });
    await expect(inviter).toBeVisible();
    await client.getByRole('button', { name: 'Зарегистрироваться', exact: true }).click();
    await client.reload();

    const inn = await unusedCompanyInn(request);
    await client.getByLabel('ИНН организации или ИП', { exact: true }).fill(inn);
    await client.getByRole('button', { name: 'Найти', exact: true }).click();
    await client.getByLabel('Мобильный телефон', { exact: true }).fill('+7 912 345-67-89');
    await client.getByLabel('Email', { exact: true }).fill('demo.' + inn + '@example.com');
    await client.getByLabel('Логин', { exact: true }).fill('demo.' + inn);
    await client.getByLabel('Пароль', { exact: true }).fill('DemoRef2026');
    await client.getByLabel('Повторите пароль', { exact: true }).fill('DemoRef2026');
    await client.getByText(/^Даю согласие на обработку персональных данных/).click();
    await client.getByText('Подтверждаю, что вправе действовать от имени компании').click();
    await client.getByRole('button', { name: 'Подключить кабинет', exact: true }).click();

    await expect(client).toHaveURL(invitation);
    await expect(inviter).toBeVisible();
    await client.getByRole('button', { name: 'Начать заявку по приглашению', exact: true }).click();
    await expect(client.getByRole('heading', { name: /^Заявка КЗ-/ })).toBeVisible();
    const draft = client.url();
    await client.goto(invitation);
    await client.getByRole('link', { name: 'Открыть мою заявку', exact: true }).click();
    await expect(client).toHaveURL(draft);
  } finally {
    await agent.close();
  }
});
