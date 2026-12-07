import { useCallback, useEffect, useRef, useState } from 'react';
import { Camera, CheckCircle2, Loader2, RefreshCw, ScanFace } from 'lucide-react';
import { carregarMotor, ler, mensagemErroCamera, poseDe, type Leitura } from '@/biometria/motorFacial';
import type { CapturaFacial } from '@/types/requisicao';

/**
 * Captura facial ao vivo com prova de vida.
 * Etapas: posicionar o rosto → olhar para a câmera → virar à esquerda → virar à direita → olhar de novo.
 * Só os quadros de frente viram amostras (descritores); os giros servem de prova de vida.
 */
interface Props {
  /** Amostras de frente coletadas: cadastro usa mais para um template estável. */
  amostras?: number;
  /** Confiança mínima de detecção de cada amostra. */
  scoreMinimo?: number;
  onConcluir: (c: CapturaFacial) => void;
  /** Texto do botão que inicia a captura. */
  rotuloIniciar?: string;
  desabilitado?: boolean;
}

type Fase = 'parado' | 'carregando' | 'posicionar' | 'frente1' | 'esquerda' | 'direita' | 'frente2' | 'concluido' | 'erro';

const INSTRUCAO: Record<Fase, string> = {
  parado: 'Posicione o colaborador de frente para a câmera, com boa iluminação.',
  carregando: 'Preparando a câmera e o reconhecimento facial…',
  posicionar: 'Centralize o rosto no contorno',
  frente1: 'Olhe para a câmera',
  esquerda: 'Vire levemente a cabeça para a ESQUERDA',
  direita: 'Agora vire levemente para a DIREITA',
  frente2: 'Volte a olhar para a câmera',
  concluido: 'Captura concluída',
  erro: '',
};
const ETAPAS: Fase[] = ['frente1', 'esquerda', 'direita', 'frente2'];
const TEMPO_LIMITE_MS = 30_000;

export default function CameraFacial({ amostras = 3, scoreMinimo = 0.6, onConcluir, rotuloIniciar = 'Iniciar câmera', desabilitado }: Props) {
  const video = useRef<HTMLVideoElement>(null);
  const stream = useRef<MediaStream | null>(null);
  const rodando = useRef(false);
  const [fase, setFase] = useState<Fase>('parado');
  const [erro, setErro] = useState('');
  const [leitura, setLeitura] = useState<Leitura | null>(null);
  const [aviso, setAviso] = useState('');
  const [coletadas, setColetadas] = useState(0);

  const parar = useCallback(() => {
    rodando.current = false;
    stream.current?.getTracks().forEach((t) => t.stop());
    stream.current = null;
  }, []);

  useEffect(() => parar, [parar]);

  async function iniciar() {
    setErro(''); setAviso(''); setColetadas(0); setLeitura(null);
    setFase('carregando');
    try {
      if (!navigator.mediaDevices?.getUserMedia) throw Object.assign(new Error(), { name: 'NotFoundError' });
      const [faceapi, s] = await Promise.all([
        carregarMotor(),
        navigator.mediaDevices.getUserMedia({ video: { facingMode: 'user', width: { ideal: 640 }, height: { ideal: 480 } }, audio: false }),
      ]);
      stream.current = s;
      const v = video.current!;
      v.srcObject = s;
      await v.play();
      rodando.current = true;
      setFase('posicionar');
      laco(faceapi);
    } catch (e) {
      parar();
      setErro((e as Error)?.message?.includes('fetch') || (e as Error)?.message?.includes('model')
        ? 'Não foi possível carregar o modelo de reconhecimento facial. Verifique a conexão e tente de novo.'
        : mensagemErroCamera(e));
      setFase('erro');
    }
  }

  async function laco(faceapi: Awaited<ReturnType<typeof carregarMotor>>) {
    const inicio = Date.now();
    let etapa: Fase = 'posicionar';
    const descritores: number[][] = [];
    let menorScore = 1;
    let viuEsquerda = false;
    let viuDireita = false;
    let estavel = 0;

    while (rodando.current) {
      if (Date.now() - inicio > TEMPO_LIMITE_MS) {
        parar();
        setErro('Tempo esgotado. Siga as instruções na tela e tente novamente.');
        setFase('erro');
        return;
      }
      const v = video.current;
      if (!v || v.readyState < 2) { await espera(100); continue; }

      const l = await ler(faceapi, v);
      if (!rodando.current) return;
      setLeitura(l);

      // ---- validações de qualidade a cada quadro
      let problema = '';
      if (!l) problema = 'Nenhum rosto detectado';
      else if (l.rostos > 1) problema = 'Mais de um rosto na imagem: apenas o colaborador deve aparecer';
      else if (l.caixa.w < 0.22) problema = 'Aproxime-se um pouco da câmera';
      else if (l.score < scoreMinimo) problema = 'Imagem pouco nítida: melhore a iluminação';
      setAviso(problema);
      if (problema || !l) { estavel = 0; await espera(120); continue; }

      const pose = poseDe(l.yaw);
      switch (etapa) {
        case 'posicionar':
          // rosto centralizado por alguns quadros seguidos
          estavel = Math.abs(l.caixa.x + l.caixa.w / 2 - 0.5) < 0.2 ? estavel + 1 : 0;
          if (estavel >= 3) etapa = 'frente1';
          break;
        case 'frente1':
          if (pose === 'frente') { descritores.push(Array.from(l.descritor)); menorScore = Math.min(menorScore, l.score); etapa = 'esquerda'; }
          break;
        case 'esquerda':
          // vídeo espelhado: "esquerda" do colaborador aparece como yaw de um dos lados; aceitamos qualquer
          // lado primeiro e exigimos o oposto em seguida
          if (pose !== 'frente') { viuEsquerda = pose === 'esquerda'; viuDireita = pose === 'direita'; etapa = 'direita'; }
          break;
        case 'direita':
          if ((viuEsquerda && pose === 'direita') || (viuDireita && pose === 'esquerda')) {
            viuEsquerda = viuDireita = true; etapa = 'frente2';
          }
          break;
        case 'frente2':
          if (pose === 'frente') {
            descritores.push(Array.from(l.descritor));
            menorScore = Math.min(menorScore, l.score);
            setColetadas(descritores.length);
            if (descritores.length >= amostras) {
              parar();
              setFase('concluido');
              onConcluir({ amostras: descritores, scoreDeteccao: menorScore, vivacidadeAprovada: viuEsquerda && viuDireita });
              return;
            }
            await espera(180); // espaça as amostras (quadros diferentes)
          }
          break;
      }
      setFase(etapa);
      setColetadas(descritores.length);
      await espera(90);
    }
  }

  const ativa = ['posicionar', 'frente1', 'esquerda', 'direita', 'frente2'].includes(fase);
  const etapaIdx = ETAPAS.indexOf(fase);
  const ok = ativa && !aviso && !!leitura;

  return (
    <div className="camera-facial">
      <div className={`camera-facial__palco ${ativa ? 'ativa' : ''}`}>
        <video ref={video} playsInline muted className="camera-facial__video" />
        {ativa && <div className={`camera-facial__guia ${ok ? 'ok' : ''}`} aria-hidden="true" />}
        {!ativa && (
          <div className="camera-facial__vazio">
            {fase === 'carregando' ? <Loader2 size={40} className="girando" />
              : fase === 'concluido' ? <CheckCircle2 size={44} color="var(--brand)" />
              : <ScanFace size={44} />}
          </div>
        )}
        {ativa && (
          <div className="camera-facial__instrucao" role="status" aria-live="assertive">
            <strong>{INSTRUCAO[fase]}</strong>
            {aviso && <span className="camera-facial__aviso">{aviso}</span>}
          </div>
        )}
      </div>

      {ativa && (
        <div className="camera-facial__etapas" aria-label="Progresso da captura">
          {ETAPAS.map((e, i) => (
            <span key={e} className={i < etapaIdx ? 'feita' : i === etapaIdx ? 'atual' : ''}>
              {e === 'frente1' ? 'Frente' : e === 'esquerda' ? 'Giro 1' : e === 'direita' ? 'Giro 2' : `Amostras ${coletadas}/${amostras}`}
            </span>
          ))}
        </div>
      )}

      {fase === 'erro' && <div className="alerta alerta--estoque">{erro}</div>}
      {(fase === 'parado' || fase === 'carregando') && <p className="camera-facial__dica">{INSTRUCAO[fase]}</p>}

      {(fase === 'parado' || fase === 'erro' || fase === 'concluido') && (
        <button type="button" className="btn btn--primario camera-facial__botao" onClick={iniciar} disabled={desabilitado}>
          {fase === 'parado' ? <><Camera size={16} /> {rotuloIniciar}</> : <><RefreshCw size={16} /> Capturar novamente</>}
        </button>
      )}
      {ativa && (
        <button type="button" className="btn camera-facial__botao" onClick={() => { parar(); setFase('parado'); }}>
          Cancelar captura
        </button>
      )}
    </div>
  );
}

const espera = (ms: number) => new Promise((r) => setTimeout(r, ms));
