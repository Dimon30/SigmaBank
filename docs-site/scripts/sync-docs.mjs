// Собирает содержимое сайта из репозитория: README.md, docs/ и THIRD_PARTY_NOTICES.md → content/.
// Источник правды остаётся в репозитории; content/ генерируется перед каждым запуском и в git не хранится.
// Ссылки переписываются: между документами — на страницы сайта, на остальные файлы — на GitHub.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const SITE = path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const ROOT = path.dirname(SITE);
const CONTENT = path.join(SITE, 'content');
const GITHUB = 'https://github.com/Dimon30/SigmaBank';
const BRANCH = 'dev';

const LABELS = {
  'intro.md': 'О проекте',
  'process.md': 'Кредитный процесс',
  'state-machine.md': 'Статусы заявки',
  'scoring-and-decision.md': 'Скоринг и решение',
  'test-scenarios.md': 'Сценарии проверки',
  'architecture.md': 'Обзор архитектуры',
  'data-model.md': 'Модель данных',
  'api.md': 'API',
  'sources.md': 'Источники и форматы',
  'research.md': 'Исследование',
  'assumptions.md': 'Допущения',
  'roadmap.md': 'Развитие',
  'github-pages.md': 'GitHub Pages',
  'third-party-notices.md': 'Лицензии',
};

/** Путь в content/ для файла репозитория или null, если файл на сайт не попадает. */
function destOf(repoPath) {
  if (repoPath === 'README.md') return 'intro.md';
  if (repoPath === 'THIRD_PARTY_NOTICES.md') return 'third-party-notices.md';
  if (repoPath.startsWith('docs/')) return repoPath.slice('docs/'.length);
  return null;
}

function rewriteLink(target, source) {
  if (/^[a-z][a-z0-9+.-]*:/i.test(target) || target.startsWith('#')) return target;
  const hash = target.indexOf('#');
  const anchor = hash >= 0 ? target.slice(hash) : '';
  const resolved = path.posix.normalize(path.posix.join(path.posix.dirname(source), decodeURI(hash >= 0 ? target.slice(0, hash) : target)));
  const clean = resolved.replace(/\/$/, '');
  const abs = path.join(ROOT, clean);
  if (!fs.existsSync(abs)) throw new Error(`Ссылка на несуществующий файл: ${target} в ${source}`);
  const isDir = fs.statSync(abs).isDirectory();
  if (clean === 'docs/adr') return `/adr${anchor}`;
  const dest = !isDir && destOf(clean);
  if (dest) {
    const rel = path.posix.relative(path.posix.dirname(destOf(source)), dest);
    return `${rel.startsWith('.') ? rel : `./${rel}`}${anchor}`;
  }
  return `${GITHUB}/${isDir ? 'tree' : 'blob'}/${BRANCH}/${clean.split('/').map(encodeURIComponent).join('/')}${anchor}`;
}

/** Переписывает ссылки вне блоков кода. */
function rewriteLinks(text, source) {
  let fence = false;
  return text
    .split('\n')
    .map((line) => {
      if (/^\s*(```|~~~)/.test(line)) fence = !fence;
      if (fence) return line;
      return line.replace(/\]\(([^)\s]+)\)/g, (_, target) => `](${rewriteLink(target, source)})`);
    })
    .join('\n');
}

function frontMatter(fields) {
  const lines = Object.entries(fields).map(([k, v]) => `${k}: ${typeof v === 'string' ? JSON.stringify(v) : v}`);
  return `---\n${lines.join('\n')}\n---\n\n`;
}

function writeDoc(source) {
  const dest = destOf(source);
  const text = fs.readFileSync(path.join(ROOT, source), 'utf8');
  const fields = { custom_edit_url: `${GITHUB}/edit/${BRANCH}/${source}` };
  if (dest === 'intro.md') fields.slug = '/';
  const adr = /^adr\/(\d{4})-/.exec(dest);
  if (adr) {
    const title = /^#\s+(.+)$/m.exec(text)?.[1] ?? dest;
    fields.sidebar_label = title.replace(/^ADR-/, '');
    fields.sidebar_position = Number(adr[1]);
  } else if (LABELS[dest]) {
    fields.sidebar_label = LABELS[dest];
  }
  const out = path.join(CONTENT, dest);
  fs.mkdirSync(path.dirname(out), { recursive: true });
  fs.writeFileSync(out, frontMatter(fields) + rewriteLinks(text, source));
}

function walk(dir) {
  return fs.readdirSync(path.join(ROOT, dir), { withFileTypes: true }).flatMap((e) =>
    e.isDirectory() ? walk(`${dir}/${e.name}`) : [`${dir}/${e.name}`],
  );
}

fs.rmSync(CONTENT, { recursive: true, force: true });
const sources = ['README.md', 'THIRD_PARTY_NOTICES.md', ...walk('docs')];
for (const source of sources) {
  if (source.endsWith('.md')) writeDoc(source);
  else {
    const out = path.join(CONTENT, destOf(source));
    fs.mkdirSync(path.dirname(out), { recursive: true });
    fs.copyFileSync(path.join(ROOT, source), out);
  }
}
console.log(`Документация собрана в content/: ${sources.length} файлов`);
