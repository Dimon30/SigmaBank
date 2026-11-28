import { defineConfig } from '@playwright/test';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
const OUT = fileURLToPath(new URL('../../.metrics/tests/e2e/', import.meta.url));

/**
 * Сквозной тест через настоящий браузер. Используется установленный Google Chrome (channel: 'chrome'),
 * браузеры Playwright не скачиваются. Стенд должен быть запущен: docker compose up -d --build --wait.
 */
export default defineConfig({
  testDir: './specs',
  outputDir: path.join(OUT, 'results'),
  timeout: 180_000,
  expect: { timeout: 30_000 },
  retries: 0,
  workers: 1,
  globalTeardown: './metrics-teardown.mjs',
  reporter: [['list'], ['html', { open: 'never', outputFolder: path.join(OUT, 'html') }],
    ['json', { outputFile: path.join(OUT, 'results.json') }], ['junit', { outputFile: path.join(OUT, 'junit.xml') }]],
  use: {
    channel: process.env.PLAYWRIGHT_CHANNEL ?? 'chrome',
    headless: true,
    locale: 'ru-RU',
    viewport: { width: 1440, height: 900 },
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
});
