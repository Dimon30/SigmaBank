// Собирает содержимое сайта из репозитория: README.md, docs/ и THIRD_PARTY_NOTICES.md → content/.
// Источник правды остаётся в репозитории; content/ генерируется перед каждым запуском и в git не хранится.
// Ссылки переписываются: между документами — на страницы сайта, на остальные файлы — на GitHub.
// Картинки и файлы из HTML-тегов копируются в .repo-static/ (статика сайта), блоки GitHub «> [!NOTE]» — в блоки Docusaurus.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const SITE = path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const ROOT = path.dirname(SITE);
const CONTENT = path.join(SITE, 'content');
const STATIC = path.join(SITE, '.repo-static');
const BASE_URL = process.env.DOCS_BASE_URL ?? '/';
const GITHUB = 'https://github.com/Dimon30/SigmaBank';
const BRANCH = process.env.DOCS_SOURCE_BRANCH ?? 'dev';
const ALERTS = { NOTE: 'note', TIP: 'tip', IMPORTANT: 'info', WARNING: 'warning', CAUTION: 'danger' };

const LABELS = {
  'intro.md': 'О проекте',
  'process.md': 'Кредитный процесс',
  'state-machine.md': 'Статусы заявки',
  'scoring-and-decision.md': 'Скоринг и решение',
  'form-drafts.md': 'Сохранение черновиков',
  'document-upload-load.md': 'Нагрузка при загрузке документов',
  'load-stream-security.md': 'Нагрузка, SSE и защита помощника',
  'sql-injection-audit.md': 'Проверка SQL-запросов',
  'test-scenarios.md': 'Сценарии проверки',
  'sales-referrals.md': 'Агентские продажи',
  'order-checkout.md': 'Покупка оборудования',
  'final-feedback-evidence.md': 'Замечания жюри',
  'architecture.md': 'Обзор архитектуры',
  'data-model.md': 'Модель данных',
  'document-storage-access.md': 'Хранение документов и доступ',
  'api.md': 'API',
  'sources.md': 'Источники и форматы',
  'research.md': 'Исследование',
  'assumptions.md': 'Допущения',
  'roadmap.md': 'Развитие',
  'github-pages.md': 'GitHub Pages',
  'server-deployment.md': 'Деплой на сервер',
  'metrics.md': 'Метрики проекта',
  'third-party-notices.md': 'Лицензии',
};

/** Путь в content/ для файла репозитория или null, если файл на сайт не попадает. */
function destOf(repoPath) {
  if (repoPath === 'README.md') return 'intro.md';
  if (repoPath === 'THIRD_PARTY_NOTICES.md') return 'third-party-notices.md';
  if (repoPath.startsWith('docs/')) return repoPath.slice('docs/'.length);
  return null;
}

function copyStatic(repoPath) {
  const relative = repoPath.slice('docs/'.length);
  const out = path.join(STATIC, 'files', relative);
  fs.mkdirSync(path.dirname(out), { recursive: true });
  fs.copyFileSync(path.join(ROOT, repoPath), out);
  return `${BASE_URL}files/${relative}`;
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
  const dest = isDir ? null : destOf(clean);
  if (dest?.endsWith('.md')) {
    const rel = path.posix.relative(path.posix.dirname(destOf(source)), dest);
    return `${rel.startsWith('.') ? rel : `./${rel}`}${anchor}`;
  }
  if (!isDir && clean.startsWith('docs/')) return `pathname://${copyStatic(clean)}${anchor}`;
  return `${GITHUB}/${isDir ? 'tree' : 'blob'}/${BRANCH}/${clean.split('/').map(encodeURIComponent).join('/')}${anchor}`;
}

/**
 * Ссылка из HTML-тега: файлы из docs/ становятся статикой сайта, остальные файлы репозитория — ссылками на GitHub.
 * В href статика идёт через pathname:// — иначе проверка ссылок Docusaurus ищет такой маршрут и не находит.
 */
function rewriteHtmlLink(attr, target, source) {
  if (/^[a-z][a-z0-9+.-]*:/i.test(target) || target.startsWith('#')) return target;
  const resolved = path.posix.normalize(path.posix.join(path.posix.dirname(source), decodeURI(target)));
  if (!fs.existsSync(path.join(ROOT, resolved))) throw new Error(`Ссылка на несуществующий файл: ${target} в ${source}`);
  if (!resolved.startsWith('docs/') || resolved.endsWith('.md')) return rewriteLink(target, source);
  const url = copyStatic(resolved);
  return attr === 'href' ? `pathname://${url}` : url;
}

/** Переписывает ссылки вне блоков кода и превращает блоки GitHub «> [!NOTE]» в блоки Docusaurus. */
function rewriteLinks(text, source) {
  let fence = false;
  let alert = null;
  const out = [];
  for (const line of text.split('\n')) {
    if (/^\s*(```|~~~)/.test(line)) fence = !fence;
    if (fence) {
      out.push(line);
      continue;
    }
    const start = /^>\s*\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\]\s*$/.exec(line);
    if (start) {
      alert = ALERTS[start[1]];
      out.push(`:::${alert}`, '');
      continue;
    }
    if (alert && !line.startsWith('>')) {
      out.push('', ':::');
      alert = null;
    }
    const body = alert ? line.replace(/^>\s?/, '') : line;
    out.push(
      body
        .replace(/\]\(([^)\s]+)\)/g, (_, target) => `](${rewriteLink(target, source)})`)
        .replace(/\b(src|href)="([^"]+)"/g, (_, attr, target) => `${attr}="${rewriteHtmlLink(attr, target, source)}"`),
    );
  }
  if (alert) out.push('', ':::');
  return out.join('\n');
}

function frontMatter(fields) {
  const lines = Object.entries(fields).map(([k, v]) => `${k}: ${typeof v === 'string' ? JSON.stringify(v) : v}`);
  return `---\n${lines.join('\n')}\n---\n\n`;
}

function writeDoc(source) {
  const dest = destOf(source);
  const text = fs.readFileSync(path.join(ROOT, source), 'utf8');
  const fields = { custom_edit_url: `${GITHUB}/edit/${BRANCH}/${source}` };
  if (dest === 'intro.md') {
    fields.slug = '/';
    fields.title = 'SigmaBank — кредитный кабинет для бизнеса';
    fields.hide_title = true;
  }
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
fs.rmSync(STATIC, { recursive: true, force: true });
fs.mkdirSync(STATIC, { recursive: true });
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
