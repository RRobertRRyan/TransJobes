import { useEffect, useState } from 'react';
import { ImageOff } from 'lucide-react';
import { requisicaoApi } from '@/api/services';
import { Modal } from '@/components/ui/Modal';
import type { Requisicao } from '@/types/requisicao';

const dataHora = (iso: string) => new Date(iso).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' });

/**
 * Miniaturas das fotos de uma requisição. As imagens não têm URL pública: são baixadas com o token
 * (endpoint autenticado que confere a equipe) e exibidas como blob local.
 */
export default function FotosAnexadas({ r }: { r: Requisicao }) {
  const [urls, setUrls] = useState<Record<number, string | null>>({});
  const [ampliada, setAmpliada] = useState<number | null>(null);

  useEffect(() => {
    let vivo = true;
    const criadas: string[] = [];
    r.anexos.forEach((a) => {
      requisicaoApi.anexo(r.id, a.id)
        .then((b) => { const u = URL.createObjectURL(b); criadas.push(u); if (vivo) setUrls((x) => ({ ...x, [a.id]: u })); })
        .catch(() => vivo && setUrls((x) => ({ ...x, [a.id]: null })));
    });
    return () => { vivo = false; criadas.forEach((u) => URL.revokeObjectURL(u)); };
  }, [r.id, r.anexos]);

  if (!r.anexos.length) return null;
  const sel = r.anexos.find((a) => a.id === ampliada);

  return (
    <>
      <div className="fotos-upload__lista" aria-label="Fotos anexadas">
        {r.anexos.map((a) => (
          <button key={a.id} type="button" className="foto-mini foto-mini--botao" title={`${a.nomeOriginal} · ampliar`}
            onClick={() => setAmpliada(a.id)} disabled={!urls[a.id]}>
            {urls[a.id] ? <img src={urls[a.id]!} alt={`Foto anexada: ${a.nomeOriginal}`} />
              : urls[a.id] === null ? <ImageOff size={18} aria-label="Foto indisponível" /> : <span className="foto-mini__carregando" />}
          </button>
        ))}
      </div>
      <Modal largo titulo={sel ? `Foto · requisição #${r.id}` : ''} aberto={!!sel} onFechar={() => setAmpliada(null)}>
        {sel && urls[sel.id] && (
          <figure className="foto-ampliada">
            <img src={urls[sel.id]!} alt={`Foto anexada: ${sel.nomeOriginal}`} />
            <figcaption>{sel.nomeOriginal} · enviada por {sel.enviadoPor ?? '—'} em {dataHora(sel.enviadoEm)}</figcaption>
          </figure>
        )}
      </Modal>
    </>
  );
}
