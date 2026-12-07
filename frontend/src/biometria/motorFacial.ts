/**
 * Motor de reconhecimento facial no navegador (@vladmandic/face-api, TensorFlow.js).
 *
 * O navegador só EXTRAI descritores (128 floats) de quadros ao vivo; quem compara e decide é o servidor.
 * A biblioteca (~1,3 MB) e os pesos (~6,6 MB em /models/face-api) são carregados sob demanda,
 * apenas quando uma tela biométrica é aberta.
 *
 * Prova de vida (básica): o colaborador precisa virar levemente a cabeça para um lado e para o outro.
 * Medimos o "yaw" pela posição do nariz em relação ao centro dos olhos; uma foto parada não varia.
 * Isso barra foto impressa/tela estática, mas NÃO substitui um anti-spoofing dedicado contra vídeo.
 */
type FaceApi = typeof import('@vladmandic/face-api');

let carregando: Promise<FaceApi> | null = null;
const URL_MODELOS = '/models/face-api';

/** Carrega a biblioteca e os 3 modelos uma única vez por sessão. */
export function carregarMotor(): Promise<FaceApi> {
  carregando ??= (async () => {
    const faceapi = await import('@vladmandic/face-api');
    // aguarda o backend do TensorFlow.js (WebGL; cai para CPU/WASM se indisponível)
    await (faceapi.tf as unknown as { ready?: () => Promise<void> }).ready?.();
    await Promise.all([
      faceapi.nets.tinyFaceDetector.loadFromUri(URL_MODELOS),
      faceapi.nets.faceLandmark68Net.loadFromUri(URL_MODELOS),
      faceapi.nets.faceRecognitionNet.loadFromUri(URL_MODELOS),
    ]);
    return faceapi;
  })().catch((e) => {
    carregando = null; // permite tentar de novo
    throw e;
  });
  return carregando;
}

export interface Leitura {
  /** Confiança da detecção (0..1). */
  score: number;
  descritor: Float32Array;
  /** Giro horizontal aproximado: negativo = esquerda, positivo = direita (≈ -0,5..0,5). */
  yaw: number;
  /** Caixa do rosto normalizada (0..1) em relação ao vídeo. */
  caixa: { x: number; y: number; w: number; h: number };
  /** Quantos rostos aparecem no quadro. */
  rostos: number;
}

/** Analisa o quadro atual do vídeo. Retorna null se não houver rosto. */
export async function ler(faceapi: FaceApi, video: HTMLVideoElement): Promise<Leitura | null> {
  const opcoes = new faceapi.TinyFaceDetectorOptions({ inputSize: 320, scoreThreshold: 0.4 });
  const todos = await faceapi.detectAllFaces(video, opcoes).withFaceLandmarks().withFaceDescriptors();
  if (!todos.length) return null;
  // usa o maior rosto (o mais próximo da câmera)
  const r = todos.reduce((a, b) => (b.detection.box.area > a.detection.box.area ? b : a));
  const p = r.landmarks.positions;
  // 68 pontos: 36-41 olho esquerdo, 42-47 olho direito, 30 ponta do nariz
  const media = (i: number, j: number) => {
    let x = 0; for (let k = i; k <= j; k++) x += p[k].x; return x / (j - i + 1);
  };
  const olhoE = media(36, 41);
  const olhoD = media(42, 47);
  const distOlhos = Math.max(1, Math.abs(olhoD - olhoE));
  const yaw = (p[30].x - (olhoE + olhoD) / 2) / distOlhos;
  const b = r.detection.box;
  const vw = video.videoWidth || 1;
  const vh = video.videoHeight || 1;
  return {
    score: r.detection.score,
    descritor: r.descriptor,
    yaw,
    caixa: { x: b.x / vw, y: b.y / vh, w: b.width / vw, h: b.height / vh },
    rostos: todos.length,
  };
}

/** Desafio de prova de vida: precisa passar por frente, um lado e o outro. */
export const LIMIAR_GIRO = 0.12;
export type Pose = 'frente' | 'esquerda' | 'direita';
export const poseDe = (yaw: number): Pose => (yaw < -LIMIAR_GIRO ? 'esquerda' : yaw > LIMIAR_GIRO ? 'direita' : 'frente');

/** Mensagem amigável para erros de câmera do getUserMedia. */
export function mensagemErroCamera(e: unknown): string {
  if (!window.isSecureContext)
    return 'A câmera só funciona em conexão segura (HTTPS) ou em localhost. Acesse o sistema por HTTPS.';
  const nome = (e as DOMException)?.name;
  switch (nome) {
    case 'NotAllowedError':
    case 'SecurityError':
      return 'Permissão da câmera negada. Libere o acesso à câmera nas configurações do navegador e tente de novo.';
    case 'NotFoundError':
    case 'OverconstrainedError':
      return 'Nenhuma câmera encontrada neste dispositivo.';
    case 'NotReadableError':
      return 'A câmera está em uso por outro aplicativo. Feche-o e tente de novo.';
    default:
      return 'Não foi possível acessar a câmera.';
  }
}
