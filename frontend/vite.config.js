import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The dev server proxies the API, media, and WebSocket traffic to Spring Boot.
// In production the built assets are served by Spring Boot itself.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': { target: 'http://localhost:8081', changeOrigin: true },
      '/media': { target: 'http://localhost:8081', changeOrigin: true },
      '/ws': { target: 'ws://localhost:8081', ws: true }
    }
  },
  build: {
    outDir: 'dist',
    sourcemap: false
  }
});
