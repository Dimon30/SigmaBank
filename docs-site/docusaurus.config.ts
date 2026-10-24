import type { Config } from '@docusaurus/types';

// Сайт собирается из README.md и docs/ репозитория: scripts/sync-docs.mjs копирует их в content/.
// Адрес и базовый путь задаются при публикации, например DOCS_BASE_URL=/SigmaBank/docs/.
const REPO = 'https://github.com/Dimon30/SigmaBank';

const config: Config = {
  title: 'SigmaBank',
  tagline: 'Умный кредитный кабинет предпринимателя',
  favicon: 'img/favicon.svg',
  url: process.env.DOCS_URL ?? 'http://localhost:3002',
  baseUrl: process.env.DOCS_BASE_URL ?? '/',
  // .repo-static/ заполняет scripts/sync-docs.mjs: картинки и файлы, на которые README ссылается из HTML-тегов
  staticDirectories: ['static', '.repo-static'],

  onBrokenLinks: 'throw',
  onBrokenAnchors: 'throw',

  i18n: { defaultLocale: 'ru', locales: ['ru'] },

  markdown: {
    // .md читается как CommonMark, а не MDX: в документах встречаются <JWT>, фигурные скобки и т. п.
    format: 'detect',
    mermaid: true,
    hooks: { onBrokenMarkdownLinks: 'throw' },
  },
  themes: ['@docusaurus/theme-mermaid'],

  presets: [
    [
      'classic',
      {
        docs: {
          path: 'content',
          routeBasePath: '/',
          sidebarPath: './sidebars.ts',
        },
        blog: false,
        pages: false,
        theme: { customCss: './src/css/custom.css' },
      },
    ],
  ],

  themeConfig: {
    colorMode: { defaultMode: 'light', respectPrefersColorScheme: true },
    docs: { sidebar: { hideable: true } },
    tableOfContents: { minHeadingLevel: 2, maxHeadingLevel: 3 },
    navbar: {
      title: 'SigmaBank',
      logo: { alt: 'SigmaBank', src: 'img/logo.svg' },
      items: [
        { to: '/', label: 'О проекте', position: 'left', activeBaseRegex: '^/$' },
        { to: '/architecture', label: 'Архитектура', position: 'left' },
        { to: '/api', label: 'API', position: 'left' },
        { to: '/test-scenarios', label: 'Сценарии проверки', position: 'left' },
        { href: REPO, label: 'GitHub', position: 'right' },
      ],
    },
    footer: {
      copyright: 'SigmaBank · кейс «Умный кредитный кабинет предпринимателя» · хакатон «Альфа-Будущее», 2026',
    },
    mermaid: { theme: { light: 'neutral', dark: 'dark' } },
    prism: { additionalLanguages: ['bash'] },
  },
};

export default config;
