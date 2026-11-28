import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';

// В dev-режиме /api проксируется на локальный api (:8080); в контейнере это делает nginx.
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', 'VITE_');
  const metricsEnv = loadEnv(mode, '.', 'METRICS_');
  const origin = env['VITE_API_ORIGIN'];
  if (origin) {
    const url = new URL(origin);
    if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password || url.pathname !== '/' || url.search || url.hash) {
      throw new Error('VITE_API_ORIGIN must be an HTTP(S) origin without credentials or a path.');
    }
    if (env['VITE_PAGES'] === 'true' && url.protocol !== 'https:') throw new Error('GitHub Pages requires an HTTPS API origin.');
  }
  return {
    base: env['VITE_BASE_PATH'] || '/',
    publicDir: '../shared/public',
    plugins: [react()],
    server: {
      port: 5173,
      proxy: {
        '/api': { target: 'http://localhost:8080', changeOrigin: false },
      },
    },
    build: {
      sourcemap: metricsEnv['METRICS_SOURCEMAP'] === 'true',
      chunkSizeWarningLimit: 1500,
    },
  };
});
