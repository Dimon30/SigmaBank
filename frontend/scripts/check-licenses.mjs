// Проверка лицензий production-зависимостей фронтенда (ADR-0008: только бесплатные ресурсы).
// Использование: pnpm licenses list --prod --json | node scripts/check-licenses.mjs
import { readFileSync } from 'node:fs';

const ALLOWED = new Set([
  'MIT', 'Apache-2.0', 'ISC', 'BSD-2-Clause', 'BSD-3-Clause', '0BSD', 'CC0-1.0', 'Unlicense', 'MIT AND ISC',
]);

const report = JSON.parse(readFileSync(0, 'utf8'));
const violations = Object.entries(report)
  .filter(([license]) => !ALLOWED.has(license))
  .flatMap(([license, pkgs]) => pkgs.map((p) => `${p.name}@${p.versions?.join(',') ?? '?'} — ${license}`));

const total = Object.values(report).reduce((n, pkgs) => n + pkgs.length, 0);
if (violations.length) {
  console.error(`Недопустимые лицензии (${violations.length}):\n  ${violations.join('\n  ')}`);
  process.exit(1);
}
console.log(`Лицензии в порядке: ${total} пакетов, все из списка разрешённых.`);
