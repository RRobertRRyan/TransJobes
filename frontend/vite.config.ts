import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import path from 'node:path';

export default defineConfig({
  plugins: [react()],
  resolve: { alias: { '@': path.resolve(__dirname, 'src') } },
  // Configuração de PostCSS própria e vazia: impede o Vite de procurar
  // um postcss.config.js em pastas acima (ex.: de outro projeto com Tailwind)
  css: { postcss: {} },
  server: {
    port: 5173,
    open: true,
    // usado por "npm run dev:api": encaminha /api para o backend Spring Boot
    proxy: { '/api': 'http://localhost:8080' },
  },
});
