import { defineConfig } from 'vite';

export default defineConfig({
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      '/api/auth': 'http://127.0.0.1:8081',
      '/api': 'http://127.0.0.1:8082'
    }
  }
});
