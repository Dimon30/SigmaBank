import { test as base } from '@playwright/test';
import { beginMetrics, finishMetrics } from './browser-metrics';
export * from '@playwright/test';

/** Coverage spans every page fixture; explicit secondary browser contexts remain supported. */
export const test = base.extend({
  page: async ({ page }, use) => {
    await beginMetrics(page, 'client-web', 'suite');
    try { await use(page); } finally { await finishMetrics(page, false); }
  },
});
