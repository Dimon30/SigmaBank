import { expect, test, type Locator } from '../fixtures';

const client = process.env.CLIENT_URL ?? 'http://localhost:3000';
const bank = process.env.BANK_URL ?? 'http://localhost:3001';

function gate() {
  let release!: () => void;
  const wait = new Promise<void>(resolve => { release = resolve; });
  return { wait, release };
}

async function expectCentered(status: Locator) {
  await expect(status).toBeVisible();
  const distance = await status.evaluate(element => {
    const box = element.getBoundingClientRect();
    const ink = [...element.children].map(child => child.getBoundingClientRect());
    const dx = Math.min(...ink.map(r => r.left)) + Math.max(...ink.map(r => r.right)) - box.left - box.right;
    const dy = Math.min(...ink.map(r => r.top)) + Math.max(...ink.map(r => r.bottom)) - box.top - box.bottom;
    return Math.max(Math.abs(dx), Math.abs(dy)) / 2;
  });
  // Вращение квадратного SVG может расширять его видимую рамку на несколько пикселей.
  expect(distance).toBeLessThan(3);
}

for (const viewport of [{ width: 390, height: 844 }, { width: 1440, height: 900 }]) {
  test.describe(`Индикаторы загрузки на ширине ${viewport.width}`, () => {
    test.use({ viewport });

    test('вход агента показывает один статус в центре экрана до загрузки страницы', async ({ page }) => {
      const chunk = gate();
      await page.route(/\/CabinetRoutes(?:-[\w-]+\.js|\.tsx)(?:\?.*)?$/, async route => {
        await chunk.wait;
        await route.continue();
      });
      await page.goto(client + '/sales/login', { waitUntil: 'commit' });
      const pending = page.getByRole('status').filter({ hasText: 'Загружаем страницу…' });
      try {
        await expectCentered(pending);
        expect(await pending.boundingBox()).toMatchObject({ x: 0, y: 0, ...viewport });
      } finally {
        chunk.release();
      }
      await expect(page.getByRole('heading', { name: 'Вход для агента по продажам' })).toBeVisible();
      await expect(pending).toBeHidden();
    });

    test('пока проверяется заказ, индикатор занимает область под заголовком', async ({ page }) => {
      const preview = gate();
      await page.route('**/api/v1/public/referrals/preview', async route => {
        await preview.wait;
        await route.fulfill({ status: 404, json: { code: 'ORDER_NOT_FOUND', message: 'Заказ недоступен' } });
      });
      await page.goto(client + '/orders/test-order');
      const pending = page.getByRole('main').getByRole('status');
      try {
        await expect(page.getByRole('heading', { name: 'Заказ', exact: true })).toBeVisible();
        await expectCentered(pending);
        const box = (await pending.boundingBox())!;
        expect(box.y).toBeGreaterThan(0);
        expect(box.height).toBeGreaterThan(viewport.height / 2);
      } finally {
        preview.release();
      }
      await expect(page.getByRole('heading', { name: 'Заказ недоступен' })).toBeVisible();
      await expect(pending).toBeHidden();
    });

    test('очередь банка сохраняет доступ к фильтрам при загрузке только списка', async ({ page }) => {
      const queue = gate();
      await page.goto(bank + '/login');
      await page.route('**/api/v1/bank/applications?*', async route => {
        await queue.wait;
        await route.fulfill({ json: { items: [], total: 0, page: 0, size: 20 } });
      });
      await page.getByRole('button', { name: /Аналитикова Мария Викторовна/ }).click();
      const list = page.getByRole('tabpanel');
      const pending = list.getByRole('status');
      try {
        await expect(page.getByRole('tab').first()).toBeEnabled();
        await expectCentered(pending);
        expect((await pending.boundingBox())!.height).toBeLessThan(viewport.height / 3);
      } finally {
        queue.release();
      }
      await expect(list.getByText('В этой группе заявок нет.')).toBeVisible();
      await expect(pending).toBeHidden();
    });
  });
}
