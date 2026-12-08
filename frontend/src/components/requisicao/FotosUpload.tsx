import { useEffect, useRef, useState } from 'react';
import { Camera, ImagePlus, X } from 'lucide-react';

export const TIPOS_FOTO = ['image/jpeg', 'image/png', 'image/webp'];
export const TAMANHO_MAX_FOTO = 5 * 1024 * 1024; // igual ao limite do servidor
export const MAX_FOTOS = 5;
const LADO_MAX = 1600; // px: suficiente para ver desgaste/rasgo, com arquivo pequeno

export interface FotoSelecionada { id: number; arquivo: File; url: string }
let seq = 0;

/**
 * Recomprime no navegador: reduz para até 1600 px e regrava em JPEG.
 * Além de deixar o envio leve no celular, remove os metadados EXIF (inclusive a localização GPS da foto).
 * Se o navegador não conseguir decodificar, envia o arquivo original (o servidor valida de novo).
 */
async function otimizar(f: File): Promise<File> {
  try {
    const bmp = await createImageBitmap(f);
    const escala = Math.min(1, LADO_MAX / Math.max(bmp.width, bmp.height));
    const canvas = document.createElement('canvas');
    canvas.width = Math.round(bmp.width * escala);
    canvas.height = Math.round(bmp.height * escala);
    canvas.getContext('2d')!.drawImage(bmp, 0, 0, canvas.width, canvas.height);
    bmp.close();
    const blob = await new Promise<Blob | null>((ok) => canvas.toBlob(ok, 'image/jpeg', 0.85));
    if (!blob) return f;
    const nome = f.name.replace(/\.[^.]+$/, '') + '.jpg';
    return new File([blob], nome, { type: 'image/jpeg', lastModified: Date.now() });
  } catch {
    return f;
  }
}

interface Props {
  valor: FotoSelecionada[];
  onChange: (f: FotoSelecionada[]) => void;
  onErro: (msg: string) => void;
  obrigatoria?: boolean;
}

/** Seleção de fotos (galeria ou câmera do celular), com miniatura, remoção e validação de tipo/tamanho. */
export default function FotosUpload({ valor, onChange, onErro, obrigatoria }: Props) {
  const galeria = useRef<HTMLInputElement>(null);
  const camera = useRef<HTMLInputElement>(null);
  const [processando, setProcessando] = useState(false);
  const atual = useRef(valor);
  atual.current = valor;

  // libera as URLs das miniaturas ao sair da tela
  useEffect(() => () => atual.current.forEach((f) => URL.revokeObjectURL(f.url)), []);

  async function adicionar(lista: FileList | null) {
    if (!lista?.length) return;
    const novos: FotoSelecionada[] = [];
    setProcessando(true);
    try {
      for (const f of Array.from(lista)) {
        if (valor.length + novos.length >= MAX_FOTOS) { onErro(`No máximo ${MAX_FOTOS} fotos por solicitação.`); break; }
        if (!TIPOS_FOTO.includes(f.type)) { onErro(`"${f.name}": envie JPG, PNG ou WEBP.`); continue; }
        const arq = await otimizar(f);
        if (arq.size > TAMANHO_MAX_FOTO) { onErro(`"${f.name}" passa de 5 MB.`); continue; }
        novos.push({ id: ++seq, arquivo: arq, url: URL.createObjectURL(arq) });
      }
    } finally {
      setProcessando(false);
    }
    if (novos.length) onChange([...valor, ...novos]);
  }

  function remover(id: number) {
    const f = valor.find((x) => x.id === id);
    if (f) URL.revokeObjectURL(f.url);
    onChange(valor.filter((x) => x.id !== id));
  }

  return (
    <div className="fotos-upload">
      <div className="fotos-upload__cab">
        <span className="campo__rotulo">
          Fotos do estado atual do EPI {obrigatoria ? <strong>(obrigatória para troca)</strong> : '(opcional)'}
        </span>
        <span className="fotos-upload__dica">JPG, PNG ou WEBP · até 5 MB cada · máx. {MAX_FOTOS}</span>
      </div>
      <div className="fotos-upload__lista">
        {valor.map((f) => (
          <figure key={f.id} className="foto-mini">
            <img src={f.url} alt={`Foto ${f.arquivo.name}`} />
            <button type="button" className="foto-mini__remover" aria-label={`Remover ${f.arquivo.name}`} title="Remover foto"
              onClick={() => remover(f.id)}><X size={14} /></button>
          </figure>
        ))}
        {valor.length < MAX_FOTOS && (
          <>
            <button type="button" className="foto-add" disabled={processando} onClick={() => camera.current?.click()}>
              <Camera size={20} /><span>Tirar foto</span>
            </button>
            <button type="button" className="foto-add" disabled={processando} onClick={() => galeria.current?.click()}>
              <ImagePlus size={20} /><span>{processando ? 'Preparando…' : 'Escolher arquivo'}</span>
            </button>
          </>
        )}
      </div>
      {/* capture="environment": no celular abre direto a câmera traseira */}
      <input ref={camera} type="file" accept={TIPOS_FOTO.join(',')} capture="environment" hidden
        onChange={(e) => { adicionar(e.target.files); e.target.value = ''; }} />
      <input ref={galeria} type="file" accept={TIPOS_FOTO.join(',')} multiple hidden
        onChange={(e) => { adicionar(e.target.files); e.target.value = ''; }} />
    </div>
  );
}
