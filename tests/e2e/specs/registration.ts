import { randomInt } from 'node:crypto';
import { expect, type APIRequestContext, type Page } from '@playwright/test';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';

export async function unusedCompanyInn(request: APIRequestContext) {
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

export async function registerTestCompany(client: Page, request: APIRequestContext, companyInn?: string) {
  const inn = companyInn ?? await unusedCompanyInn(request);
  await client.getByLabel('ИНН организации или ИП', { exact: true }).fill(inn);
  await client.getByRole('button', { name: 'Найти', exact: true }).click();
  await client.getByLabel('Мобильный телефон', { exact: true }).fill('+7 912 345-67-89');
  await client.getByLabel('Email', { exact: true }).fill('demo.' + inn + '@example.com');
  await client.getByLabel('Логин', { exact: true }).fill('demo.' + inn);
  await client.getByLabel('Пароль', { exact: true }).fill('DemoRef2026');
  await client.getByLabel('Повторите пароль', { exact: true }).fill('DemoRef2026');
  await client.getByText(/^Даю согласие на обработку персональных данных/).click();
  await client.getByText('Подтверждаю, что вправе действовать от имени компании').click();
  await client.getByRole('button', { name: 'Зарегистрироваться в SigmaBank', exact: true }).click();
}
