import { useMemo, useState } from 'react';
import { BarChart3, List, RefreshCw, Search } from 'lucide-react';
import { movimentacaoApi } from '@/api/services';
import { useCarregar } from '@/hooks/useCarregar';
import { Modal } from '@/components/ui/Modal';
import { TipoBadge } from '@/components/ui/Badges';
import { RankingChart } from '@/components/charts/Charts';
import type { ItemRanking, Movimentacao } from '@/types';
import { data, moeda, numero } from '@/utils/format';

const semAcento = (s: string) => s.normalize('NFD').replace(/\p{M}/gu, '').toLocaleLowerCase('pt-BR');

const mesLongo = (ym: string) => {
  const [a, m] = ym.split('-').map(Number);
  const t = new Date(a, m - 1, 1).toLocaleDateString('pt-BR', { month: 'long', year: 'numeric' });
  return t.charAt(0).toUpperCase() + t.slice(1);
};

/** Recorte do mês dentro do período do filtro (o 1º e o último mês podem ser parciais). */
export function intervaloDoMes(mes: string, periodo: { inicio: string; fim: string }) {
  const [a, m] = mes.split('-').map(Number);
  const ultimo = new Date(a, m, 0).getDate();
  const ini = `${mes}-01`, fim = `${mes}-${String(ultimo).padStart(2, '0')}`;
  return { inicio: ini < periodo.inicio ? periodo.inicio : ini, fim: fim > periodo.fim ? periodo.fim : fim };
}

/** Movimentação que casa com a busca: EPI (descrição, código, CA), funcionário (nome, matrícula) ou documento. */
export function casaBusca(m: Movimentacao, busca: string) {
  const termos = semAcento(busca).split(/\s+/).filter(Boolean);
  if (!termos.length) return true;
  const alvo = semAcento([m.epiDescricao, m.epiCodigo, m.epiCa, m.funcionarioNome, m.funcionarioMatricula, m.documento, m.fornecedor]
    .filter(Boolean).join(' '));
  return termos.every((t) => alvo.includes(t));
}

/**
 * Painel lateral com as movimentações de um mês da tendência, nos mesmos filtros da Visão Geral
 * (período, categoria e equipe). Busca ao digitar e alternância lista ↔ gráfico (valor por EPI).
 * `daEquipe`: ids dos funcionários da equipe filtrada (null = sem filtro de equipe).
 */
export default function GavetaMovimentosMes({ mes, periodo, categoria, equipe, daEquipe, onFechar }: {
  mes: string | null; periodo: { inicio: string; fim: string }; categoria: string; equipe: string;
  daEquipe: Set<number> | null; onFechar: () => void;
}) {
  const [busca, setBusca] = useState('');
  const [visao, setVisao] = useState<'lista' | 'grafico'>('lista');
  const intervalo = mes ? intervaloDoMes(mes, periodo) : null;
  const { dados, carregando, erro, recarregar } = useCarregar(
    () => (intervalo ? movimentacaoApi.listar({ ...intervalo, categoria: categoria || undefined }) : Promise.resolve([] as Movimentacao[])),
    [intervalo?.inicio, intervalo?.fim, categoria]);

  const doFiltro = useMemo(() => (dados ?? []).filter((m) => !daEquipe || (m.funcionarioId != null && daEquipe.has(m.funcionarioId))), [dados, daEquipe]);
  const lista = useMemo(() => doFiltro.filter((m) => casaBusca(m, busca))
    .sort((a, b) => b.data.localeCompare(a.data) || b.id - a.id), [doFiltro, busca]);
  const totais = useMemo(() => {
    const t = { ENTREGA: 0, ENTRADA: 0, BAIXA: 0, DEVOLUCAO: 0 };
    lista.forEach((m) => { t[m.tipo] += Number(m.valorTotal) || 0; });
    return t;
  }, [lista]);
  const porEpi = useMemo((): ItemRanking[] => {
    const mapa = new Map<number, ItemRanking & { valor: number }>();
    lista.filter((m) => m.tipo === 'ENTREGA').forEach((m) => {
      const it = mapa.get(m.epiId) ?? { id: m.epiId, nome: m.epiDescricao, quantidade: 0, valor: 0 };
      it.quantidade += m.quantidade; it.valor += Number(m.valorTotal) || 0;
      mapa.set(m.epiId, it);
    });
    return [...mapa.values()].sort((a, b) => b.valor - a.valor).slice(0, 10);
  }, [lista]);

  const fechar = () => { setBusca(''); onFechar(); };
  const contexto = [categoria, equipe.replace(/^Equipe\s+/i, '')].filter(Boolean).join(' · ');
  const parcial = intervalo && mes && (intervalo.inicio !== `${mes}-01` || Number(intervalo.fim.slice(8)) !== new Date(Number(mes.slice(0, 4)), Number(mes.slice(5)), 0).getDate());

  return (
    <Modal titulo={mes ? `Movimentações de ${mesLongo(mes)}` : 'Movimentações'} aberto={!!mes} onFechar={fechar} classe="modal--gaveta">
      <div className="gaveta-mes">
        <p className="gaveta-mes__contexto">
          {intervalo && (parcial ? `${data(intervalo.inicio)} a ${data(intervalo.fim)}` : 'Mês inteiro')}
          {contexto && ` · ${contexto}`}
        </p>

        <div className="gaveta-mes__ferramentas">
          <label className="gaveta-mes__busca">
            <Search size={15} aria-hidden="true" />
            <input type="search" value={busca} onChange={(e) => setBusca(e.target.value)} autoFocus
              placeholder="Buscar EPI, funcionário ou documento" aria-label="Buscar nas movimentações do mês" />
          </label>
          <div className="alternador" role="group" aria-label="Forma de exibição">
            <button type="button" aria-pressed={visao === 'lista'} onClick={() => setVisao('lista')}><List size={14} /> Lista</button>
            <button type="button" aria-pressed={visao === 'grafico'} onClick={() => setVisao('grafico')}><BarChart3 size={14} /> Gráfico</button>
          </div>
        </div>

        {erro ? (
          <div className="alerta alerta--estoque alerta--acao">
            <span>{erro}</span>
            <button type="button" className="btn btn--mini" onClick={() => void recarregar()}><RefreshCw size={14} /> Tentar de novo</button>
          </div>
        ) : !dados && carregando ? (
          <div className="pilha-curta" aria-busy="true">
            {Array.from({ length: 6 }, (_, i) => <span key={i} className="esqueleto" style={{ height: 34 }} />)}
          </div>
        ) : (
          <>
            <dl className="gaveta-mes__totais" aria-live="polite">
              <div><dt>Movimentações</dt><dd>{numero(lista.length)}{busca && doFiltro.length !== lista.length ? ` de ${numero(doFiltro.length)}` : ''}</dd></div>
              <div><dt>Saídas</dt><dd>{moeda(totais.ENTREGA)}</dd></div>
              <div><dt>Entradas</dt><dd>{moeda(totais.ENTRADA)}</dd></div>
              <div><dt>Baixas</dt><dd>{moeda(totais.BAIXA)}</dd></div>
            </dl>

            {!lista.length ? (
              <div className="vazio">
                {busca ? <>Nada encontrado para “{busca}”. <button type="button" className="link-botao" onClick={() => setBusca('')}>Limpar a busca</button></>
                  : 'Nenhuma movimentação neste mês para os filtros atuais.'}
              </div>
            ) : visao === 'grafico' ? (
              <div>
                <h4 className="gaveta-mes__subtitulo">Saídas por EPI (R$){porEpi.length === 10 ? ' · top 10' : ''}</h4>
                {porEpi.length ? <RankingChart dados={porEpi} /> : <div className="vazio">Nenhuma saída {busca ? 'para essa busca' : 'neste mês'}.</div>}
              </div>
            ) : (
              <div className="tabela-wrap">
                <table className="gaveta-mes__tabela">
                  <thead>
                    <tr><th>Data</th><th>Tipo</th><th>EPI</th><th>Funcionário / doc.</th><th className="num">Qtd.</th><th className="num">Valor</th></tr>
                  </thead>
                  <tbody>
                    {lista.map((m) => (
                      <tr key={m.id}>
                        <td>{data(m.data)}</td>
                        <td><TipoBadge tipo={m.tipo} /></td>
                        <td className="gaveta-mes__quebra">{m.epiDescricao}<small>{m.epiCodigo}{m.epiCa ? ` · CA ${m.epiCa}` : ''}</small></td>
                        <td className="gaveta-mes__quebra">{m.funcionarioNome ?? m.fornecedor ?? '—'}{m.documento && <small>Doc. {m.documento}</small>}</td>
                        <td className="num">{numero(m.quantidade)}</td>
                        <td className="num">{moeda(Number(m.valorTotal) || 0)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </>
        )}
      </div>
    </Modal>
  );
}
