/**
 * Copia os pesos do face-api usados pelo sistema para public/models/face-api,
 * de onde são baixados pelo navegador só quando uma tela biométrica é aberta.
 *   - tiny_face_detector  : detecção rápida (celular/tablet)
 *   - face_landmark_68    : pontos do rosto (alinhamento e prova de vida)
 *   - face_recognition    : descritor de 128 dimensões (ResNet-34)
 * Executado automaticamente no "npm install" (postinstall).
 */
import { copyFileSync, existsSync, mkdirSync, readdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const raiz = join(dirname(fileURLToPath(import.meta.url)), '..');
const origem = join(raiz, 'node_modules', '@vladmandic', 'face-api', 'model');
const destino = join(raiz, 'public', 'models', 'face-api');
const MODELOS = ['tiny_face_detector_model', 'face_landmark_68_model', 'face_recognition_model'];

if (!existsSync(origem)) {
  console.warn('[modelos-face] @vladmandic/face-api não instalado; nada copiado.');
  process.exit(0);
}
mkdirSync(destino, { recursive: true });
const arquivos = readdirSync(origem).filter((f) => MODELOS.some((m) => f.startsWith(m)));
arquivos.forEach((f) => copyFileSync(join(origem, f), join(destino, f)));
console.log(`[modelos-face] ${arquivos.length} arquivos copiados para public/models/face-api`);
