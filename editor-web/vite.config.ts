import { defineConfig } from 'vite';
import path from 'node:path';

export default defineConfig({
  base: './',
  build: {
    outDir: path.resolve(__dirname, '../app/src/main/assets/editor'),
    emptyOutDir: true,
    target: 'es2020',
    assetsInlineLimit: 8192,
    sourcemap: false,
    rollupOptions: {
      output: {
        entryFileNames: 'editor.js',
        chunkFileNames: 'chunk-[name].js',
        assetFileNames: 'editor.[ext]',
      },
    },
  },
});
