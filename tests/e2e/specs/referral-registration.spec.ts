import { expect, test } from '../fixtures';
import { registerTestCompany } from './registration';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';

test('регистрация из приглашения возвращает к его подтверждению', async ({ page: client, browser, request }) => {
  const agent = await browser.newPage();
  try {
    await agent.goto(clientUrl + '/sales?section=invitations');
    await agent.getByRole('button', { name: /Анна Орлова/ }).click();
    await expect(agent.getByRole('link', { name: 'Приглашения', exact: true })).toHaveAttribute('aria-current', 'page');
    await agent.getByRole('button', { name: 'Создать приглашение', exact: true }).click();
    const shareLink = agent.getByRole('textbox', { name: 'Ссылка для клиента' });
    await expect(shareLink).toBeVisible();
    const invitation = await shareLink.inputValue();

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
  } finally {
    await agent.close();
  }
});
