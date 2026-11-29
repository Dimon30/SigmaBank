import { expect, test } from '../fixtures';
import { seedInvitation } from './legacy-invitation';
import { registerTestCompany } from './registration';

test('регистрация из приглашения возвращает к его подтверждению', async ({ page: client, request }) => {
  const { url: invitation } = await seedInvitation(request);
  await client.goto(invitation);
  const inviter = client.getByRole('heading', { name: 'Вас приглашает Анна Орлова' });
  await expect(inviter).toBeVisible();
  await client.getByRole('button', { name: 'Зарегистрироваться в SigmaBank', exact: true }).click();
  await client.reload();

  await registerTestCompany(client, request);

  await expect(client).toHaveURL(invitation);
  await expect(inviter).toBeVisible();
  await client.getByRole('button', { name: 'Начать заявку по приглашению', exact: true }).click();
  await expect(client.getByRole('heading', { name: /^Заявка КЗ-/ })).toBeVisible();
  const draft = client.url();
  await client.goto(invitation);
  await client.getByRole('link', { name: 'Открыть мою заявку', exact: true }).click();
  await expect(client).toHaveURL(draft);
});
