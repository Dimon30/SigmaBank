import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// В dev-режиме /api проксируется на локальный api (:8080); в контейнере это делает nginx.
export default defineConfig({
  plugins: [react()],
  publicDir: '../shared/public',
  server: {
    port: 5174,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: false },
    },
  },
  build: {
    sourcemap: false,
    chunkSizeWarningLimit: 1500,
  },
});
