import { randomUUID } from 'node:crypto';
import { expect, type APIRequestContext } from '@playwright/test';

const clientUrl = process.env.CLIENT_URL ?? 'http://localhost:3000';

/** Подготавливает ранее выданную ссылку для проверки клиентского пути. */
export async function seedInvitation(request: APIRequestContext) {
  const login = await request.post(clientUrl + '/api/v1/auth/demo-login', { data: { login: 'demo-agent' } });
  expect(login.ok()).toBeTruthy();
  const { accessToken } = await login.json();
  const response = await request.post(clientUrl + '/api/v1/sales/referrals', {
    headers: { Authorization: 'Bearer ' + accessToken, 'Idempotency-Key': randomUUID() },
  });
  expect(response.ok()).toBeTruthy();
  const { id, token } = await response.json() as { id: string; token: string };
  return { id, url: clientUrl + '/referral/' + encodeURIComponent(token) };
}
