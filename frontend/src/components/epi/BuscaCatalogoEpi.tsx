import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react';
import { Barcode, Loader2, Search } from 'lucide-react';
import { catalogoEpiApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { situacaoCa, type CatalogoEpi } from '@/types/catalogo';
import { data } from '@/utils/format';

/** Parece código de barras (EAN/UPC/Code128 numérico): só dígitos, 8 ou mais. */
const pareceCodigoBarras = (s: string) => /^\d{8,}$/.test(s.replace(/\s+/g, ''));

interface Props {
  /** Item escolhido (clique, Enter ou leitura de código de barras cadastrado). */
  onSelecionar: (item: CatalogoEpi) => void;
  /** Leitura de um código de barras que ainda não está no book: o formulário pode guardá-lo no EPI. */
  onCodigoNaoEncontrado?: (codigo: string) => void;
  disabled?: boolean;
}

/**
 * Busca instantânea no Book Rumo enquanto digita (código de barras, CA, SAP ou descrição).
 * Funciona com leitor de código de barras USB/Bluetooth (ele "digita" o código e manda Enter):
 * o Enter não envia o formulário; se o código for de um item do book, o item é selecionado na hora.
 */
export default function BuscaCatalogoEpi({ onSelecionar, onCodigoNaoEncontrado, disabled }: Props) {
  const id = useId();
  const [texto, setTexto] = useState('');
  const [itens, setItens] = useState<CatalogoEpi[]>([]);
  const [aberto, setAberto] = useState(false);
  const [ativo, setAtivo] = useState(0);
  const [carregando, setCarregando] = useState(false);
  const [erro, setErro] = useState<string | null>(null);
  const [aviso, setAviso] = useState<string | null>(null);
  const controle = useRef<AbortController | null>(null);
  const atraso = useRef<ReturnType<typeof setTimeout>>(undefined);
  /** Texto que gerou a lista mostrada (para o Enter não usar uma lista de um texto anterior). */
  const itensDe = useRef('');
  const caixa = useRef<HTMLDivElement>(null);

  /** Resultado da busca; null = cancelada por uma busca mais nova ou com erro (não é "nada encontrado"). */
  async function pesquisar(q: string): Promise<CatalogoEpi[] | null> {
    controle.current?.abort();
    const termo = q.trim();
    if (termo.length < 2) { setItens([]); itensDe.current = ''; setCarregando(false); return []; }
    const c = new AbortController();
    controle.current = c;
    setCarregando(true); setErro(null);
    try {
      const r = await catalogoEpiApi.buscar(termo, c.signal);
      if (c.signal.aborted) return null;
      setItens(r); itensDe.current = termo; setAtivo(0); setAberto(true);
      return r;
    } catch (e) {
      if (!c.signal.aborted) setErro(mensagemErro(e));
      return null;
    } finally {
      if (!c.signal.aborted) setCarregando(false);
    }
  }

  // busca 250 ms depois da última tecla
  useEffect(() => {
    if (texto) setAviso(null); // o aviso do código não encontrado some quando a pessoa volta a digitar
    atraso.current = setTimeout(() => { void pesquisar(texto); }, 250);
    return () => clearTimeout(atraso.current);
  }, [texto]);

  useEffect(() => () => controle.current?.abort(), []);
  useEffect(() => { // fecha ao clicar fora
    const fora = (e: MouseEvent) => { if (!caixa.current?.contains(e.target as Node)) setAberto(false); };
    document.addEventListener('mousedown', fora);
    return () => document.removeEventListener('mousedown', fora);
  }, []);

  function escolher(item: CatalogoEpi) {
    onSelecionar(item);
    setTexto(''); setItens([]); setAberto(false); setAviso(null);
  }

  async function teclar(e: KeyboardEvent<HTMLInputElement>) {
    if (e.key === 'ArrowDown') { e.preventDefault(); setAberto(true); setAtivo((i) => Math.min(i + 1, itens.length - 1)); return; }
    if (e.key === 'ArrowUp') { e.preventDefault(); setAtivo((i) => Math.max(i - 1, 0)); return; }
    if (e.key === 'Escape') { if (aberto) { e.preventDefault(); e.stopPropagation(); setAberto(false); } return; }
    if (e.key !== 'Enter') return;
    e.preventDefault(); // o leitor manda Enter: não pode enviar o formulário do EPI
    const q = texto.trim();
    if (!q) return;
    // o leitor digita mais rápido que o atraso da busca: cancela a busca agendada e pesquisa já com o texto completo
    clearTimeout(atraso.current);
    const lista = itensDe.current === q ? itens : await pesquisar(q);
    if (lista === null) return; // cancelada ou com erro (a mensagem de erro já aparece)
    const codigo = q.replace(/\s+/g, '');
    const porCodigo = lista.find((i) => i.codigoBarras === codigo);
    if (porCodigo) { escolher(porCodigo); return; }
    if (pareceCodigoBarras(q) && !lista.length) {
      onCodigoNaoEncontrado?.(codigo);
      setTexto('');
      setAviso(`Código ${codigo} não está no book: ele foi colocado no campo "Código de barras". `
        + 'Agora busque o item pela descrição ou pelo CA para vincular.');
      return;
    }
    if (lista.length) escolher(lista[Math.min(ativo, lista.length - 1)]);
  }

  return (
    <div className="busca-catalogo" ref={caixa}>
      <div className="busca-catalogo__campo">
        <Search size={16} aria-hidden="true" />
        <input
          value={texto} disabled={disabled} autoComplete="off" spellCheck={false}
          placeholder="Leia o código de barras ou digite CA, código SAP ou descrição"
          role="combobox" aria-expanded={aberto && itens.length > 0} aria-controls={`${id}-lista`} aria-autocomplete="list"
          aria-activedescendant={aberto && itens[ativo] ? `${id}-${itens[ativo].id}` : undefined}
          onChange={(e) => setTexto(e.target.value)} onKeyDown={(e) => void teclar(e)}
          onFocus={() => itens.length && setAberto(true)} />
        {carregando ? <Loader2 size={16} className="girando" aria-label="Buscando" /> : <Barcode size={16} aria-hidden="true" />}
      </div>
      {erro && <small className="busca-catalogo__erro" role="alert">{erro}</small>}
      {aviso && <small className="busca-catalogo__aviso" role="status">{aviso}</small>}
      {aberto && texto.trim().length >= 2 && !carregando && (
        <ul className="busca-catalogo__lista" id={`${id}-lista`} role="listbox">
          {itens.length === 0 && <li className="busca-catalogo__vazio">Nenhum item do Book Rumo para “{texto.trim()}”.</li>}
          {itens.map((i, n) => {
            const sit = i.exigeCa ? situacaoCa(i.validadeCa) : 'sem-data';
            return (
              <li key={i.id} id={`${id}-${i.id}`} role="option" aria-selected={n === ativo}
                className={n === ativo ? 'ativo' : undefined}
                onMouseEnter={() => setAtivo(n)} onMouseDown={(e) => { e.preventDefault(); escolher(i); }}>
                <strong>{i.epi}</strong>
                <span className="busca-catalogo__linha">
                  {i.nomeSap !== i.epi && <span>{i.nomeSap}</span>}
                  <span>{i.exigeCa ? `CA ${i.cas.join(' / ')}` : 'Sem CA (NA)'}</span>
                  {i.exigeCa && (
                    <span className={`selo-ca selo-ca--${sit}`}>
                      {sit === 'vencido' ? `Vencido em ${data(i.validadeCa)}` : sit === 'sem-data' ? 'Sem validade'
                        : `${sit === 'vencendo' ? 'Vence' : 'Válido até'} ${data(i.validadeCa)}`}
                    </span>
                  )}
                  {i.sapFerrovia.length > 0 && <span>SAP {i.sapFerrovia.join(' / ')}</span>}
                  {i.codigoBarras && <span><Barcode size={12} aria-hidden="true" /> {i.codigoBarras}</span>}
                </span>
                {i.estoque.length > 0 && (
                  <small className="busca-catalogo__estoque">No estoque: {i.estoque.map((e) => `${e.codigo} · ${e.descricao}`).join('; ')}</small>
                )}
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}
