import type { Page } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
import { createRequire } from 'node:module';
import crypto from 'node:crypto';

const require = createRequire(import.meta.url);
const v8ToIstanbul = require('v8-to-istanbul');
const active = new Map<Page, { app: string; scenario: string; vitals: Record<string, number>; errors: number }>();

export async function beginMetrics(page: Page, app: string, scenario = 'credit-flow') {
  if (process.env.METRICS_COLLECT !== '1' || active.has(page)) return;
  const sample = { app, scenario, vitals: {} as Record<string, number>, errors: 0 };
  active.set(page, sample);
  page.on('request', request => {
    if (request.isNavigationRequest() && request.frame() === page.mainFrame() && request.url().startsWith('http')) {
      const bankOrigin = new URL(process.env.BANK_URL ?? 'http://localhost:3001').origin;
      sample.app = new URL(request.url()).origin === bankOrigin ? 'bank-web' : 'client-web';
    }
    if (!request.url().endsWith('/api/v1/telemetry/vitals')) return;
    try {
      const data = request.postDataJSON();
      if (['LCP', 'INP', 'CLS'].includes(data.name) && Number.isFinite(data.value)) sample.vitals[data.name] = data.value;
    } catch { /* Other requests are not measurements. */ }
  });
  page.on('pageerror', () => sample.errors++);
  await page.coverage.startJSCoverage({ resetOnNavigation: false });
}

export async function finishMetrics(page: Page, navigate = true) {
  const sample = active.get(page);
  if (!sample || page.isClosed()) return;
  active.delete(page);
  const entries = await page.coverage.stopJSCoverage();
  const coverage: Record<string, any> = {};
  let missingMaps = 0;
  for (const entry of entries.filter(e => /\/assets\/.*\.js$/.test(e.url))) {
    const response = await page.request.get(entry.url + '.map');
    if (!response.ok()) { missingMaps++; continue; }
    const map = await response.json();
    const scriptPath = path.resolve(ROOT, 'frontend', sample.app, 'dist/assets', path.basename(new URL(entry.url).pathname));
    const converter = v8ToIstanbul(scriptPath, 0, { source: entry.source, sourceMap: { sourcemap: map } });
    await converter.load();
    converter.applyCoverage(entry.functions);
    Object.assign(coverage, converter.toIstanbul());
  }
  // visibilitychange finalizes Web Vitals for this document, including INP and CLS.
  if (navigate) await page.goto('about:blank');
  await new Promise(resolve => setTimeout(resolve, 100));
  const dir = path.resolve(ROOT, '.metrics/browser-samples');
  fs.mkdirSync(dir, { recursive: true });
  fs.writeFileSync(path.join(dir, crypto.randomUUID()+'.json'), JSON.stringify({ ...sample, coverage, missingMaps }));
  return sample.errors;
}

export async function finishAllMetrics() {
  for (const page of [...active.keys()]) await finishMetrics(page);
}
