import { expect, test } from '../fixtures';
import { registerTestCompany } from './registration';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';

test('после регистрации покупатель возвращается к ранее выданному приглашению', async ({ page: client, request }) => {
  const invitation = clientUrl + '/referral/' + 'A'.repeat(43);
  const agentName = 'Анна Орлова';
  // В новой базе исторических приглашений нет. Воспроизводим ответы их просмотра.
  await client.route('**/api/v1/public/referrals/preview', route => route.fulfill({ json: { agentName } }));
  await client.route('**/api/v1/client/referrals/preview', route => route.fulfill({ json: {
    agentName, program: 'EXTERNAL', expiresAt: '2099-01-01T00:00:00Z', applicationId: null,
  } }));
  await client.goto(invitation);
  const inviter = client.getByRole('heading', { name: 'Вас приглашает Анна Орлова' });
  await expect(inviter).toBeVisible();
  await client.getByRole('button', { name: 'Зарегистрироваться в SigmaBank', exact: true }).click();
  await client.reload();
  await registerTestCompany(client, request);
  await expect(client).toHaveURL(invitation);
  await expect(inviter).toBeVisible();
  await expect(client.getByRole('button', { name: 'Начать заявку по приглашению', exact: true })).toBeEnabled();
});
