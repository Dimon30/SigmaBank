// Проверка лицензий production-зависимостей фронтенда (ADR-0008: только бесплатные ресурсы).
// Использование: pnpm licenses list --prod --json | node scripts/check-licenses.mjs [--policy=файл.json]
// Политика дополняет список: { "allow": [лицензии], "verified": { пакет: лицензия по файлу LICENSE } }.
import { readFileSync } from 'node:fs';

const policyArg = process.argv.find((a) => a.startsWith('--policy='));
const policy = policyArg ? JSON.parse(readFileSync(policyArg.slice('--policy='.length), 'utf8')) : {};
const verified = policy.verified ?? {};

const ALLOWED = new Set([
  'MIT', 'Apache-2.0', 'ISC', 'BSD-2-Clause', 'BSD-3-Clause', '0BSD', 'CC0-1.0', 'Unlicense', 'MIT AND ISC',
  ...(policy.allow ?? []),
]);

const report = JSON.parse(readFileSync(0, 'utf8'));
const violations = Object.entries(report)
  .flatMap(([license, pkgs]) => pkgs.map((p) => ({ ...p, license: verified[p.name] ?? license })))
  .filter((p) => !ALLOWED.has(p.license))
  .map((p) => `${p.name}@${p.versions?.join(',') ?? '?'} — ${p.license}`);

const total = Object.values(report).reduce((n, pkgs) => n + pkgs.length, 0);
if (violations.length) {
  console.error(`Недопустимые лицензии (${violations.length}):\n  ${violations.join('\n  ')}`);
  process.exit(1);
}
console.log(`Лицензии в порядке: ${total} пакетов, все из списка разрешённых.`);
