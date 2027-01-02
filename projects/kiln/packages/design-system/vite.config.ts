import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));

export default defineConfig({
  root: path.resolve(here, 'showcase'),
  base: './',
  plugins: [react()],
  resolve: {
    alias: {
      '@kiln/design-system': path.resolve(here, 'src/index.ts'),
      '@origami-src': path.resolve(here, 'src'),
    },
  },
  build: {
    outDir: path.resolve(here, 'dist-showcase'),
    emptyOutDir: true,
    sourcemap: false,
  },
});
