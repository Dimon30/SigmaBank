import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';

// В dev-режиме /api проксируется на локальный api (:8080); в контейнере это делает nginx.
export default defineConfig(({ mode }) => ({
  plugins: [react()],
  publicDir: '../shared/public',
  server: {
    port: 5174,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: false },
    },
  },
  build: {
    sourcemap: loadEnv(mode, '.', 'METRICS_').METRICS_SOURCEMAP === 'true',
    chunkSizeWarningLimit: 1500,
  },
}));
