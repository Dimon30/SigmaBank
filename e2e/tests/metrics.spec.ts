import { test, expect } from '@playwright/test';
import { beginMetrics, finishMetrics } from '../browser-metrics';

test.skip(process.env.METRICS_COLLECT !== '1', 'Only in the isolated measurement stack');
for (const app of ['client-web', 'bank-web']) {
  for (let repetition=0; repetition<5; repetition++) {
    test(`${app}: browser sample ${repetition+1}`, async ({ page }) => {
      const url = app === 'client-web' ? process.env.CLIENT_URL : process.env.BANK_URL;
      await beginMetrics(page, app, 'login-sample');
      try {
        await page.goto(`${url}/login`);
        await page.getByRole('button', { name: app === 'client-web' ? /Кофе/ : /Аналитикова Мария Викторовна/ }).click();
        if (app === 'client-web') await expect(page.getByRole('navigation', { name: 'Основная навигация' })).toBeVisible();
        else await expect(page.getByRole('heading', { name: 'Очередь заявок' })).toBeVisible();
        await page.waitForTimeout(500);
      } finally {
        const errors = await finishMetrics(page);
        expect(errors).toBe(0);
      }
    });
  }
}
