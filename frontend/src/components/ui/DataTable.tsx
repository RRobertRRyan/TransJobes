import { useEffect, useRef, useState, type ReactNode } from 'react';
import { ArrowDown, ArrowUp, ArrowUpDown, ChevronLeft, ChevronRight, Pencil, Trash2 } from 'lucide-react';
import { useOrdenacao, type TipoOrdenacao, type ValorOrdenacao } from '@/hooks/useOrdenacao';

export interface Coluna<T> {
  chave: string;
  titulo: string;
  render?: (linha: T) => ReactNode;
  /** Valor usado na ordenação (sem ele, a propriedade `chave` da linha). */
  valor?: (linha: T) => ValorOrdenacao;
  numerica?: boolean;
  /** Como ordenar: sem ele, número se `numerica`, data se os valores são datas ISO, senão texto (A–Z sem acento). */
  tipo?: TipoOrdenacao;
  /** false = o cabeçalho não ordena. */
  ordenavel?: boolean;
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
  const { ordenadas: ordenados, ordem, alternar, definir } = useOrdenacao(dados, colunas);
  const [pagina, setPagina] = useState(0);
  const topo = useRef<HTMLDivElement>(null);

  // filtro mudou a quantidade de registros: volta para a primeira página
  useEffect(() => { setPagina(0); }, [dados.length]);

  // ordem nova: volta para a primeira página
  useEffect(() => { setPagina(0); }, [ordem]);

  const totalPaginas = Math.max(1, Math.ceil(ordenados.length / tamanho));
  const paginaAtual = Math.min(pagina, totalPaginas - 1);
  const visiveis = continua ? ordenados : ordenados.slice(paginaAtual * tamanho, (paginaAtual + 1) * tamanho);
  const temAcoes = onEditar || onExcluir || acoesExtras;

  const ordenaveis = colunas.filter((c) => c.ordenavel !== false);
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
          <select aria-label="Ordenar por" value={ordem?.chave ?? ''} onChange={(e) => definir(e.target.value || null)}>
            <option value="">Ordem padrão</option>
            {ordenaveis.map((c) => <option key={c.chave} value={c.chave}>{c.titulo}</option>)}
          </select>
          <button type="button" className="btn btn--icone" disabled={!ordem}
            aria-label={ordem?.direcao === 'desc' ? 'Ordem decrescente: inverter' : 'Ordem crescente: inverter'}
            onClick={() => ordem && definir(ordem.chave, ordem.direcao === 'asc' ? 'desc' : 'asc')}>
            {ordem?.direcao === 'desc' ? <ArrowDown size={16} /> : <ArrowUp size={16} />}
          </button>
        </div>
      )}
      <div className={`tabela-wrap ${continua ? 'tabela-wrap--continua' : ''}`}>
        <table className="tabela-cards">
          <thead>
            <tr>
              {colunas.map((c) => {
                if (c.ordenavel === false) return <th key={c.chave} className={c.numerica ? 'num' : ''}>{c.titulo}</th>;
                const ativa = ordem?.chave === c.chave;
                const Icone = !ativa ? ArrowUpDown : ordem.direcao === 'asc' ? ArrowUp : ArrowDown;
                return (
                  <th key={c.chave} className={`th-ordenavel ${c.numerica ? 'num' : ''} ${ativa ? 'ativa' : ''}`} tabIndex={0}
                    aria-sort={ativa ? (ordem.direcao === 'asc' ? 'ascending' : 'descending') : 'none'}
                    title={!ativa ? `Ordenar por ${c.titulo}` : 'Clique para inverter; de novo, volta à ordem padrão'}
                    onClick={() => alternar(c.chave)}
                    onKeyDown={(e) => (e.key === 'Enter' || e.key === ' ') && (e.preventDefault(), alternar(c.chave))}>
                    <span className="th-ordenavel__rotulo">
                      {c.titulo}
                      <Icone size={13} className="th-ordenavel__icone" aria-hidden />
                    </span>
                  </th>
                );
              })}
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
