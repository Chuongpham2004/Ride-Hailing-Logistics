/// <reference types="vitest/config" />
import { fileURLToPath, URL } from 'node:url';
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

/*
 * One codebase, three apps: each actor (customer, driver, staff) gets its own build and its own
 * port, i.e. its own origin. localStorage is per origin, so a reload in one app can never resume
 * another actor's session. `vite --mode driver` reads .env.driver (VITE_APP_AREA) and takes the
 * driver's port and output folder. All three call the same gateway and so the same databases.
 */
const APPS: Record<string, { port: number; outDir: string }> = {
  customer: { port: 5173, outDir: 'dist/customer' },
  driver: { port: 5174, outDir: 'dist/driver' },
  admin: { port: 5175, outDir: 'dist/admin' },
};

export default defineConfig(({ mode }) => {
  const app = APPS[mode] ?? APPS.customer;
  return {
    plugins: [react(), tailwindcss()],
    resolve: {
      alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
    },
    server: {
      // Every port is inside the gateway's CORS allow-list (http://localhost:*).
      port: app.port,
      strictPort: true,
    },
    preview: { port: app.port, strictPort: true },
    build: {
      outDir: app.outDir,
      emptyOutDir: true,
      // MapLibre alone is ~1.1 MB minified (6.16); it gets its own chunk.
      chunkSizeWarningLimit: 1200,
      rollupOptions: {
        output: {
          manualChunks: (id) => (id.includes('maplibre-gl') ? 'maplibre' : undefined),
        },
      },
    },
    test: {
      environment: 'jsdom',
      globals: true,
      setupFiles: ['./src/test/setup.ts'],
      // Screen tests that type and click through a whole flow can pass 5 s when every file runs at once.
      testTimeout: 15_000,
      // e2e/ holds Playwright specs that need the running stack (npm run e2e).
      include: ['src/**/*.test.{ts,tsx}'],
      css: false,
    },
  };
});
