import { expect, test } from '../fixtures';

const bank = process.env.BANK_URL ?? 'http://localhost:3001';
const client = process.env.CLIENT_URL ?? 'http://localhost:3000';

test('все разделы руководителя помещаются в шапке на телефоне и планшете', async ({ page, request }) => {
  const login = await request.post(bank + '/api/v1/auth/demo-login', { data: { login: 'head' } });
  expect(login.ok()).toBeTruthy();
  await page.addInitScript(session => sessionStorage.setItem('sc-bank-session', JSON.stringify(session)), await login.json());
  await page.goto(bank + '/dashboard');
  const links = page.getByRole('navigation', { name: 'Разделы' }).getByRole('link');
  await expect(links).toHaveCount(4);
  for (const width of [320, 481, 810, 1024]) {
    await page.setViewportSize({ width, height: 860 });
    await expect.poll(() => links.evaluateAll(elements => elements.every(element => {
      const rect = element.getBoundingClientRect();
      return rect.width > 0 && rect.left >= 0 && rect.right <= document.documentElement.clientWidth + 1;
    })), { message: 'Раздел за пределами окна при ширине ' + width }).toBe(true);
  }
});

test('на телефоне переключатель темы оставляет заголовок недоступного приглашения открытым', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 740 });
  await page.route('**/api/v1/public/referrals/preview', route => route.fulfill({
    status: 404,
    json: { code: 'NOT_FOUND', message: 'Приглашение недоступно' },
  }));
  await page.goto(client + '/referral/expired');
  const heading = page.getByRole('heading', { name: 'Приглашение недоступно' });
  await expect(heading).toBeVisible();
  const title = (await heading.boundingBox())!;
  const toggle = (await page.getByRole('button', { name: /Включить .* тему/ }).boundingBox())!;
  const overlapX = title.x < toggle.x + toggle.width && toggle.x < title.x + title.width;
  const overlapY = title.y < toggle.y + toggle.height && toggle.y < title.y + title.height;
  expect(overlapX && overlapY).toBe(false);
});
