import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { ArrowDown, ArrowUp, ArrowUpDown, ChevronLeft, ChevronRight, Pencil, Trash2 } from 'lucide-react';

export interface Coluna<T> {
  chave: string;
  titulo: string;
  render?: (linha: T) => ReactNode;
  valor?: (linha: T) => string | number | null; // usado na ordenação
  numerica?: boolean;
}

interface Props<T extends { id: number }> {
  colunas: Coluna<T>[];
  dados: T[];
  onEditar?: (linha: T) => void;
  onExcluir?: (linha: T) => void;
  acoesExtras?: (linha: T) => ReactNode;
  /** Itens por página; `null` = lista contínua (sem páginas), com cabeçalho fixo e só um contador no rodapé. */
  porPagina?: number | null;
  vazio?: string;
  /** Rótulo do contador da lista contínua, no singular e no plural (padrão: registro/registros). */
  rotuloContador?: [string, string];
}

/**
 * Tabela com ordenação, paginação (ou lista contínua, com `porPagina={null}`) e ações de Editar/Excluir em cada linha.
 * No celular cada linha vira um cartão (rótulo: valor) — ver ".tabela-cards" no global.css.
 */
export default function DataTable<T extends { id: number }>({
  colunas, dados, onEditar, onExcluir, acoesExtras, porPagina = 15, vazio = 'Nenhum registro encontrado.',
  rotuloContador = ['registro', 'registros'],
}: Props<T>) {
  const continua = porPagina === null;
  const tamanho = porPagina ?? Math.max(1, dados.length);
  const [ordem, setOrdem] = useState<{ chave: string; asc: boolean } | null>(null);
  const [pagina, setPagina] = useState(0);
  const topo = useRef<HTMLDivElement>(null);

  // filtro mudou a quantidade de registros: volta para a primeira página
  useEffect(() => { setPagina(0); }, [dados.length]);

  const ordenados = useMemo(() => {
    if (!ordem) return dados;
    const col = colunas.find((c) => c.chave === ordem.chave);
    const get = col?.valor ?? ((l: T) => (l as Record<string, unknown>)[ordem.chave] as string | number);
    return [...dados].sort((a, b) => {
      const va = get(a) ?? '';
      const vb = get(b) ?? '';
      const r = typeof va === 'number' && typeof vb === 'number' ? va - vb : String(va).localeCompare(String(vb), 'pt-BR', { numeric: true });
      return ordem.asc ? r : -r;
    });
  }, [dados, ordem, colunas]);

  const totalPaginas = Math.max(1, Math.ceil(ordenados.length / tamanho));
  const paginaAtual = Math.min(pagina, totalPaginas - 1);
  const visiveis = continua ? ordenados : ordenados.slice(paginaAtual * tamanho, (paginaAtual + 1) * tamanho);
  const temAcoes = onEditar || onExcluir || acoesExtras;

  const ordenarPor = (chave: string) => setOrdem((o) => ({ chave, asc: o?.chave === chave ? !o.asc : true }));
  const irPara = (p: number) => {
    setPagina(p);
    // mantém o início da tabela visível ao paginar (importante no celular, onde a lista é longa)
    const el = topo.current;
    if (el && el.getBoundingClientRect().top < 0) el.scrollIntoView({ behavior: 'smooth', block: 'start' });
  };

  return (
    <div ref={topo} className="tabela-bloco">
      {dados.length > 1 && (
        <div className="ordenar-celular">
          <ArrowUpDown size={15} />
          <select aria-label="Ordenar por" value={ordem?.chave ?? ''}
            onChange={(e) => setOrdem(e.target.value ? { chave: e.target.value, asc: ordem?.asc ?? true } : null)}>
            <option value="">Ordem padrão</option>
            {colunas.map((c) => <option key={c.chave} value={c.chave}>{c.titulo}</option>)}
          </select>
          <button type="button" className="btn btn--icone" disabled={!ordem}
            aria-label={ordem?.asc === false ? 'Ordem decrescente' : 'Ordem crescente'}
            onClick={() => ordem && setOrdem({ ...ordem, asc: !ordem.asc })}>
            {ordem?.asc === false ? <ArrowDown size={16} /> : <ArrowUp size={16} />}
          </button>
        </div>
      )}
      <div className={`tabela-wrap ${continua ? 'tabela-wrap--continua' : ''}`}>
        <table className="tabela-cards">
          <thead>
            <tr>
              {colunas.map((c) => (
                <th key={c.chave} className={c.numerica ? 'num' : ''} tabIndex={0}
                  aria-sort={ordem?.chave === c.chave ? (ordem.asc ? 'ascending' : 'descending') : 'none'}
                  onClick={() => ordenarPor(c.chave)}
                  onKeyDown={(e) => (e.key === 'Enter' || e.key === ' ') && (e.preventDefault(), ordenarPor(c.chave))}>
                  {c.titulo}{' '}
                  {ordem?.chave === c.chave && (ordem.asc ? <ArrowUp size={12} /> : <ArrowDown size={12} />)}
                </th>
              ))}
              {temAcoes && <th className="num">Ações</th>}
            </tr>
          </thead>
          <tbody>
            {visiveis.map((l) => (
              <tr key={l.id}>
                {colunas.map((c) => (
                  <td key={c.chave} className={c.numerica ? 'num' : ''} data-label={c.titulo}>
                    {c.render ? c.render(l) : String((l as Record<string, unknown>)[c.chave] ?? '—')}
                  </td>
                ))}
                {temAcoes && (
                  <td className="td-acoes">
                    <div className="acoes-linha">
                      {acoesExtras?.(l)}
                      {onEditar && (
                        <button className="btn" title="Editar" aria-label="Editar" onClick={() => onEditar(l)}><Pencil size={15} /></button>
                      )}
                      {onExcluir && (
                        <button className="btn excluir" title="Excluir" aria-label="Excluir" onClick={() => onExcluir(l)}><Trash2 size={15} /></button>
                      )}
                    </div>
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
        {!dados.length && <div className="vazio">{vazio}</div>}
      </div>
      {continua && dados.length > 0 && (
        <div className="paginacao paginacao--contador" aria-live="polite">
          <span>{dados.length} {dados.length === 1 ? rotuloContador[0] : rotuloContador[1]}</span>
        </div>
      )}
      {!continua && dados.length > tamanho && (
        <div className="paginacao">
          <span>{dados.length} registros · página {paginaAtual + 1} de {totalPaginas}</span>
          <div className="paginacao__botoes">
            <button className="btn" disabled={paginaAtual === 0} onClick={() => irPara(paginaAtual - 1)}>
              <ChevronLeft size={16} /> Anterior
            </button>
            <button className="btn" disabled={paginaAtual >= totalPaginas - 1} onClick={() => irPara(paginaAtual + 1)}>
              Próxima <ChevronRight size={16} />
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
