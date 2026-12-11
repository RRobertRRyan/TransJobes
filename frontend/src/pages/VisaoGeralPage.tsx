import { useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  BadgeCheck, CalendarClock, ChevronDown, DollarSign, Download, ExternalLink, FileSpreadsheet, FileText, Printer, FilterX, LineChart, PackageCheck, PackagePlus, PackageX, RefreshCw,
  Search, ShieldAlert, ShieldX, Table2, TriangleAlert, Users, Warehouse, X,
} from 'lucide-react';
import { dashboardApi, funcionarioApi, planilhaApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { useToast } from '@/components/ui/Toast';
import { imprimirComo } from '@/utils/imprimir';
import { useCarregar } from '@/hooks/useCarregar';
import { useAuth } from '@/context/AuthContext';
import KpiCard from '@/components/ui/KpiCard';
import Card from '@/components/ui/Card';
import { Campo } from '@/components/ui/Modal';
import PeriodoFiltro, { ATALHOS, atalhoAtivo, periodoPadrao, type Atalho, type Periodo } from '@/components/ui/PeriodoFiltro';
import { DonutChart, RankingLista, TendenciaChart, percentual } from '@/components/charts/Charts';
import GavetaMovimentosMes from '@/components/dashboard/GavetaMovimentosMes';
import { ModalAtualizarCa, ModalRepor } from '@/components/dashboard/AcoesAlerta';
import { CATEGORIAS, EQUIPES, type Alerta, type DashVisaoGeral, type SeveridadeAlerta } from '@/types';
import { data, hojeISO, moeda, numero } from '@/utils/format';

/** Rotas de destino dos indicadores e alertas (a tela de Estoque entende esses parâmetros). */
export const ROTA_ABAIXO_MINIMO = '/estoque?status=ABAIXO_MINIMO';
export const ROTA_CA_VENCENDO = '/estoque?ca=vencendo';
const MAX_ALERTAS = 6;

// ---------------------------------------------------------------- filtros globais (lembrados neste navegador)

interface FiltrosVisaoGeral { periodo: Periodo; categoria: string; setor: string }
const CHAVE_FILTROS = 'transjobes.visaoGeral.filtros';

/** Atalho de período ("12 meses") é salvo como atalho, para as datas andarem com o tempo; datas digitadas, como datas. */
function lerFiltrosSalvos(): FiltrosVisaoGeral {
  const padrao = { periodo: periodoPadrao(), categoria: '', setor: '' };
  try {
    const s = JSON.parse(localStorage.getItem(CHAVE_FILTROS) ?? 'null') as
      { atalho?: Atalho | null; periodo?: Periodo; categoria?: string; setor?: string } | null;
    if (!s) return padrao;
    const atalho = ATALHOS.find((a) => a.id === s.atalho);
    const periodo = atalho ? atalho.periodo()
      : s.periodo && /^\d{4}-\d{2}-\d{2}$/.test(s.periodo.inicio) && /^\d{4}-\d{2}-\d{2}$/.test(s.periodo.fim) ? s.periodo : padrao.periodo;
    return { periodo, categoria: s.categoria ?? '', setor: s.setor ?? '' };
  } catch {
    return padrao;
  }
}

function useFiltrosSalvos() {
  const [filtros, setFiltros] = useState(lerFiltrosSalvos);
  useEffect(() => {
    const atalho = atalhoAtivo(filtros.periodo);
    localStorage.setItem(CHAVE_FILTROS, JSON.stringify({
      atalho, periodo: atalho ? undefined : filtros.periodo, categoria: filtros.categoria, setor: filtros.setor,
    }));
  }, [filtros]);
  return [filtros, setFiltros] as const;
}

/** Preferências do cartão de tendência (comparar com o período anterior, gráfico ou tabela). */
const CHAVE_TENDENCIA = 'transjobes.visaoGeral.tendencia';
interface PrefTendencia { comparar: boolean; visao: 'grafico' | 'tabela' }
function usePrefTendencia() {
  const [pref, setPref] = useState<PrefTendencia>(() => {
    try {
      const s = JSON.parse(localStorage.getItem(CHAVE_TENDENCIA) ?? 'null') as Partial<PrefTendencia> | null;
      return { comparar: s?.comparar === true, visao: s?.visao === 'tabela' ? 'tabela' : 'grafico' };
    } catch {
      return { comparar: false, visao: 'grafico' };
    }
  });
  useEffect(() => { localStorage.setItem(CHAVE_TENDENCIA, JSON.stringify(pref)); }, [pref]);
  return [pref, (p: Partial<PrefTendencia>) => setPref((v) => ({ ...v, ...p }))] as const;
}

const semAcentoChave = (s: string) => s.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[^a-z0-9]/g, '');

/** "agora há pouco", "há 3 min", "às 14:05" — atualiza sozinho a cada 30 s. */
function useFrescor(momento: Date | null) {
  const [, tic] = useState(0);
  useEffect(() => { const t = setInterval(() => tic((n) => n + 1), 30_000); return () => clearInterval(t); }, []);
  if (!momento) return null;
  const min = Math.floor((Date.now() - momento.getTime()) / 60_000);
  if (min < 1) return 'agora há pouco';
  if (min < 60) return `há ${min} min`;
  return `às ${momento.toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' })}`;
}

const semMovimento = (d: DashVisaoGeral) => d.itensEntreguesPeriodo === 0
  && d.tendencia.every((s) => !s.entradas && !s.saidas && !s.baixas);

/** Visão Geral (Resumo Executivo): 6 KPIs + tendência. Tela de entrada para "bater o olho". */
export default function VisaoGeralPage() {
  const [filtros, setFiltros] = useFiltrosSalvos();
  const { periodo, categoria, setor } = filtros;
  const { dados: d, erro, carregando, recarregar } = useCarregar(
    () => dashboardApi.visaoGeral({ ...periodo, categoria: categoria || undefined, setor: setor || undefined }),
    [periodo, categoria, setor]);
  const [atualizadoEm, setAtualizadoEm] = useState<Date | null>(null);
  useEffect(() => { if (d) setAtualizadoEm(new Date()); }, [d]);
  const frescor = useFrescor(atualizadoEm);

  // equipes oficiais + setores que existem nos cadastros (ex.: "Operação")
  const funcs = useCarregar(() => funcionarioApi.listar({}), []);
  const equipes = useMemo(() => {
    const porChave = new Map<string, string>();
    [...EQUIPES, ...(funcs.dados ?? []).map((f) => f.setor ?? '')].forEach((q) => {
      const t = q.trim(); const k = t.toLocaleLowerCase('pt-BR');
      if (t && !porChave.has(k)) porChave.set(k, t);
    });
    if (setor && !porChave.has(setor.toLocaleLowerCase('pt-BR'))) porChave.set(setor.toLocaleLowerCase('pt-BR'), setor);
    return [...porChave.values()].sort((a, b) => a.localeCompare(b, 'pt-BR'));
  }, [funcs.dados, setor]);

  // ids dos funcionários da equipe filtrada (mesma comparação do backend: sem caixa/acentos/pontuação)
  const daEquipe = useMemo(() => {
    if (!setor) return null;
    const alvo = semAcentoChave(setor);
    return new Set((funcs.dados ?? []).filter((f) => f.setor && semAcentoChave(f.setor) === alvo).map((f) => f.id));
  }, [funcs.dados, setor]);

  const [pref, mudarPref] = usePrefTendencia();
  const [mesAberto, setMesAberto] = useState<string | null>(null);

  const mudar = (parcial: Partial<FiltrosVisaoGeral>) => setFiltros((f) => ({ ...f, ...parcial }));
  const limparFiltros = () => mudar({ categoria: '', setor: '' });
  const comFiltro = !!(categoria || setor);
  const equipeCurta = setor.replace(/^Equipe\s+/i, '');
  const rodapeEstoque = (txt: string) => (setor ? `${txt} · todas as equipes` : txt);
  const { usuario, podeEditar } = useAuth();
  const avisar = useToast();
  const [exportando, setExportando] = useState<'csv' | 'xlsx' | null>(null);
  async function exportar(formato: 'csv' | 'xlsx') {
    setExportando(formato);
    try {
      await planilhaApi.exportarVisaoGeral({ ...periodo, categoria: categoria || undefined, setor: setor || undefined }, formato);
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setExportando(null);
    }
  }

  return (
    <>
      <div className="card filtros filtros--visao">
        <PeriodoFiltro valor={periodo} onChange={(p) => mudar({ periodo: p })} />
        <Campo label="Categoria">
          <select value={categoria} onChange={(e) => mudar({ categoria: e.target.value })}>
            <option value="">Todas</option>
            {CATEGORIAS.map((c) => <option key={c} value={c}>{c}</option>)}
          </select>
        </Campo>
        <Campo label="Equipe">
          <select value={setor} onChange={(e) => mudar({ setor: e.target.value })}>
            <option value="">Todas</option>
            {equipes.map((q) => <option key={q} value={q}>{q}</option>)}
          </select>
        </Campo>
        <MenuExportar exportando={exportando} planilhas={podeEditar} desabilitado={!d}
          onExportar={(f) => void exportar(f)} onImprimir={() => imprimirComo('imprimindo-visao')} />
        <div className="frescor" aria-live="polite">
          <span>{carregando ? 'Atualizando…' : frescor ? `Atualizado ${frescor}` : ''}</span>
          <button type="button" className="btn btn--icone btn--fantasma" onClick={() => void recarregar()} disabled={carregando}
            title="Atualizar agora" aria-label="Atualizar agora">
            <RefreshCw size={16} className={carregando ? 'girando' : ''} />
          </button>
        </div>
      </div>

      <div className="cabecalho-impressao" aria-hidden="true">
        <strong>Visão Geral · Transjobes</strong>
        <span>Período: {data(periodo.inicio)} a {data(periodo.fim)} · Categoria: {categoria || 'todas'} · Equipe: {setor || 'todas'}</span>
        <span>Gerado em {new Date().toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' })}{usuario ? ` por ${usuario.nome}` : ''}</span>
      </div>

      {comFiltro && (
        <div className="filtros-ativos">
          <span>Filtrando por</span>
          {categoria && (
            <span className="chip-filtro">Categoria: {categoria}
              <button type="button" aria-label="Remover filtro de categoria" onClick={() => mudar({ categoria: '' })}><X size={13} /></button>
            </span>
          )}
          {setor && (
            <span className="chip-filtro" title="Vale para entregas a funcionários; estoque e CAs são de todas as equipes">Equipe: {equipeCurta}
              <button type="button" aria-label="Remover filtro de equipe" onClick={() => mudar({ setor: '' })}><X size={13} /></button>
            </span>
          )}
          <button type="button" className="btn btn--link" onClick={limparFiltros}>Limpar filtros</button>
        </div>
      )}

      {erro && (
        <div className="alerta alerta--estoque alerta--acao">
          <span>{erro}</span>
          <button type="button" className="btn btn--mini" onClick={() => void recarregar()}><RefreshCw size={14} /> Tentar de novo</button>
        </div>
      )}
      {!d && carregando && <EsqueletoVisaoGeral />}
      {d && (
        <div className={`pilha ${carregando ? 'conteudo-atualizando' : ''}`} aria-busy={carregando}>
          <div className="kpis">
            <KpiCard rotulo="Valor em estoque" valor={moeda(d.valorEmEstoque)} icone={Warehouse}
              rodape={rodapeEstoque('Saldo atual × valor unitário')} />
            <KpiCard rotulo="Custo de EPIs entregues" valor={moeda(d.custoSaidasPeriodo)} icone={DollarSign}
              cor="var(--chart-2)"
              rodape={d.variacaoCustoPct == null ? 'Sem período anterior para comparar' : (
                <span className={d.variacaoCustoPct > 0 ? 'tendencia-alta' : 'tendencia-baixa'}>
                  {d.variacaoCustoPct > 0 ? '▲' : '▼'} {Math.abs(d.variacaoCustoPct).toFixed(1).replace('.', ',')}% vs. período anterior
                </span>
              )} />
            <KpiCard rotulo="Itens entregues" valor={numero(d.itensEntreguesPeriodo)} icone={PackageCheck}
              rodape="Unidades no período" />
            <KpiCard rotulo="Funcionários atendidos" valor={numero(d.funcionariosAtendidos)} icone={Users}
              rodape="Receberam ao menos 1 EPI" />
            <KpiCard rotulo="EPIs abaixo do mínimo" valor={numero(d.episAbaixoMinimo)} icone={ShieldAlert}
              cor="var(--danger)" rodape={rodapeEstoque('Precisam de reposição')}
              para={d.episAbaixoMinimo ? ROTA_ABAIXO_MINIMO : undefined} acao="Ver itens" />
            <KpiCard rotulo="CAs vencidos / a vencer" valor={numero(d.casVencendo90Dias)} icone={BadgeCheck}
              cor="var(--warn)" rodape={rodapeEstoque('Vencidos ou nos próximos 90 dias')}
              para={d.casVencendo90Dias ? ROTA_CA_VENCENDO : undefined} acao="Ver CAs" />
          </div>

          {semMovimento(d) ? (
            <div className="card estado-vazio">
              <FilterX size={28} aria-hidden="true" />
              <strong>{comFiltro ? 'Nenhuma movimentação para esses filtros no período' : 'Nenhuma movimentação no período'}</strong>
              <span>{comFiltro ? 'Tente outra categoria ou equipe, ou limpe os filtros para ver tudo.' : 'Escolha um período maior nos atalhos acima.'}</span>
              {comFiltro && <button type="button" className="btn btn--contorno" onClick={limparFiltros}>Limpar filtros</button>}
            </div>
          ) : (
            <div className="grade-2">
              <Card titulo="Tendência mensal"
                subtitulo={`${setor ? 'Entregas da equipe (R$)' : 'Valor das saídas, entradas e baixas (R$)'} · clique num mês para detalhar`}
                acoes={(
                  <div className="cartao-acoes">
                    <label className="interruptor">
                      <input type="checkbox" checked={pref.comparar} onChange={(e) => mudarPref({ comparar: e.target.checked })} />
                      <span>Comparar com período anterior</span>
                    </label>
                    <div className="alternador" role="group" aria-label="Exibir a tendência como">
                      <button type="button" aria-pressed={pref.visao === 'grafico'} onClick={() => mudarPref({ visao: 'grafico' })} title="Gráfico">
                        <LineChart size={14} /> <span>Gráfico</span>
                      </button>
                      <button type="button" aria-pressed={pref.visao === 'tabela'} onClick={() => mudarPref({ visao: 'tabela' })} title="Tabela">
                        <Table2 size={14} /> <span>Tabela</span>
                      </button>
                    </div>
                  </div>
                )}>
                <TendenciaChart dados={d.tendencia} inicio={periodo.inicio} fim={periodo.fim}
                  anterior={d.tendenciaAnterior} comparar={pref.comparar} visao={pref.visao} onMesClick={setMesAberto} />
              </Card>
              <Card titulo="Custo por categoria"
                subtitulo={categoria ? `Entregas no período · filtrando por ${categoria}` : 'Entregas no período · clique para filtrar'}>
                <DonutChart dados={d.custoPorCategoria} rotuloTotal="Total entregue" anterior={d.custoPorCategoriaAnterior}
                  selecionado={categoria || null} onSelecionar={(c) => mudar({ categoria: c ?? '' })} />
              </Card>
            </div>
          )}

          <div className="grade-2-igual">
            <Card titulo="Top 5 EPIs por custo" subtitulo="Entregas no período">
              {d.topEpis.length ? (
                <RankingLista dados={d.topEpis}
                  link={(i) => (i.id ? `/estoque?item=${i.id}` : '/estoque')}
                  rodapeItem={(i, p) => `${numero(i.quantidade)} ${i.quantidade === 1 ? 'unidade' : 'unidades'} · ${percentual(p)} do top 5`} />
              ) : <div className="vazio">Nenhuma entrega no período{comFiltro ? ' para esses filtros' : ''}.</div>}
            </Card>
            <Card titulo="Alertas" subtitulo={categoria ? `Do mais crítico para o menos crítico · ${categoria}` : 'Do mais crítico para o menos crítico'}>
              <PainelAlertas alertas={d.alertas} totalEstoque={d.episAbaixoMinimo} totalCa={d.casVencendo90Dias}
                onAtualizado={() => void recarregar()} />
            </Card>
          </div>
        </div>
      )}
      <GavetaMovimentosMes mes={mesAberto} periodo={periodo} categoria={categoria} equipe={setor} daEquipe={daEquipe}
        onFechar={() => setMesAberto(null)} />
    </>
  );
}

/**
 * Exportar: CSV e Excel vêm do servidor com os filtros da tela (só almoxarifado, como os demais relatórios);
 * PDF usa a impressão do navegador num layout de relatório (qualquer perfil, é o que já está na tela).
 */
function MenuExportar({ exportando, planilhas, desabilitado, onExportar, onImprimir }: {
  exportando: 'csv' | 'xlsx' | null; planilhas: boolean; desabilitado: boolean;
  onExportar: (f: 'csv' | 'xlsx') => void; onImprimir: () => void;
}) {
  const [aberto, setAberto] = useState(false);
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!aberto) return;
    const fora = (e: MouseEvent) => { if (!ref.current?.contains(e.target as Node)) setAberto(false); };
    const esc = (e: KeyboardEvent) => { if (e.key === 'Escape') setAberto(false); };
    document.addEventListener('mousedown', fora); document.addEventListener('keydown', esc);
    return () => { document.removeEventListener('mousedown', fora); document.removeEventListener('keydown', esc); };
  }, [aberto]);
  const escolher = (f: () => void) => { setAberto(false); f(); };
  return (
    <div className="menu-exportar" ref={ref}>
      <button type="button" className="btn btn--contorno" aria-haspopup="menu" aria-expanded={aberto}
        disabled={desabilitado || !!exportando} onClick={() => setAberto((v) => !v)}>
        <Download size={15} /> {exportando ? 'Gerando…' : 'Exportar'} <ChevronDown size={14} />
      </button>
      {aberto && (
        <div className="menu" role="menu">
          {planilhas && (
            <>
              <button type="button" role="menuitem" onClick={() => escolher(() => onExportar('xlsx'))}>
                <FileSpreadsheet size={16} /> <span>Excel (.xlsx)<small>Uma aba por bloco</small></span>
              </button>
              <button type="button" role="menuitem" onClick={() => escolher(() => onExportar('csv'))}>
                <FileText size={16} /> <span>CSV (.csv)<small>Separado por “;”</small></span>
              </button>
            </>
          )}
          <button type="button" role="menuitem" onClick={() => escolher(onImprimir)}>
            <Printer size={16} /> <span>PDF / imprimir<small>Como está na tela</small></span>
          </button>
        </div>
      )}
    </div>
  );
}

/** Blocos de carregamento no formato da tela (6 KPIs, 2 gráficos, 2 listas). */
function EsqueletoVisaoGeral() {
  return (
    <div className="pilha" aria-busy="true" aria-label="Carregando indicadores">
      <div className="kpis">
        {Array.from({ length: 6 }, (_, i) => (
          <div key={i} className="card kpi esqueleto-card">
            <span className="esqueleto" style={{ width: '60%', height: 14 }} />
            <span className="esqueleto" style={{ width: '75%', height: 26 }} />
            <span className="esqueleto" style={{ width: '50%', height: 11 }} />
          </div>
        ))}
      </div>
      <div className="grade-2">
        <div className="card esqueleto-card"><span className="esqueleto" style={{ width: '35%', height: 16 }} /><span className="esqueleto esqueleto--grafico" /></div>
        <div className="card esqueleto-card"><span className="esqueleto" style={{ width: '45%', height: 16 }} /><span className="esqueleto esqueleto--rosca" /></div>
      </div>
      <div className="grade-2-igual">
        {[0, 1].map((k) => (
          <div key={k} className="card esqueleto-card">
            <span className="esqueleto" style={{ width: '40%', height: 16 }} />
            {[0, 1, 2, 3].map((i) => <span key={i} className="esqueleto" style={{ width: `${90 - i * 12}%`, height: 14 }} />)}
          </div>
        ))}
      </div>
    </div>
  );
}

// ---------------------------------------------------------------- Alertas

const SEVERIDADE: Record<SeveridadeAlerta, { rotulo: string; ordem: number; classe: string }> = {
  CRITICA: { rotulo: 'Crítico', ordem: 0, classe: 'critica' },
  ALTA: { rotulo: 'Alto', ordem: 1, classe: 'alta' },
  MEDIA: { rotulo: 'Atenção', ordem: 2, classe: 'media' },
};

const diasAte = (iso: string) => Math.round((new Date(iso + 'T12:00:00').getTime() - new Date(hojeISO() + 'T12:00:00').getTime()) / 864e5);

/** Ordenação defensiva (o backend já envia ordenado): severidade → estoque antes de CA → maior déficit / CA mais antigo. */
export function ordenarAlertas(lista: Alerta[]) {
  const chave = (a: Alerta) => (a.tipo === 'ESTOQUE'
    ? -(a.minimo ? ((a.minimo - (a.saldo ?? 0)) / a.minimo) * 1e6 + (a.minimo - (a.saldo ?? 0)) : 0)
    : a.validadeCa ? new Date(a.validadeCa).getTime() / 864e5 : 0);
  return [...lista].sort((x, y) =>
    SEVERIDADE[x.severidade ?? 'MEDIA'].ordem - SEVERIDADE[y.severidade ?? 'MEDIA'].ordem
    || (x.tipo === y.tipo ? 0 : x.tipo === 'ESTOQUE' ? -1 : 1)
    || chave(x) - chave(y));
}

function detalhe(a: Alerta) {
  if (a.tipo === 'ESTOQUE' && a.saldo != null && a.minimo != null) {
    return a.saldo <= 0 ? `Sem saldo · mínimo ${numero(a.minimo)}`
      : `Saldo ${numero(a.saldo)} de mínimo ${numero(a.minimo)} · faltam ${numero(a.minimo - a.saldo)}`;
  }
  if (a.tipo === 'CA' && a.validadeCa) {
    const n = diasAte(a.validadeCa);
    const ca = a.ca ? `CA ${a.ca}` : 'CA';
    if (n < 0) return `${ca} vencido há ${-n} ${n === -1 ? 'dia' : 'dias'} (${data(a.validadeCa)})`;
    if (n === 0) return `${ca} vence hoje`;
    return `${ca} vence em ${n} ${n === 1 ? 'dia' : 'dias'} (${data(a.validadeCa)})`;
  }
  return a.mensagem;
}

function iconeAlerta(a: Alerta) {
  if (a.tipo === 'ESTOQUE') return (a.saldo ?? 1) <= 0 ? PackageX : TriangleAlert;
  return a.severidade === 'CRITICA' ? ShieldX : CalendarClock;
}

type AbaAlertas = 'TODOS' | 'ESTOQUE' | 'CA';
const semAcentoBusca = (s: string) => s.normalize('NFD').replace(/\p{M}/gu, '').toLocaleLowerCase('pt-BR');

/** Alertas com busca ao digitar, abas Todos/Estoque/CA e ações no próprio alerta (Repor, Atualizar CA). */
export function PainelAlertas({ alertas, totalEstoque, totalCa, onAtualizado }: {
  alertas: Alerta[]; totalEstoque: number; totalCa: number; onAtualizado?: () => void;
}) {
  const { podeEditar } = useAuth();
  const [aba, setAba] = useState<AbaAlertas>('TODOS');
  const [busca, setBusca] = useState('');
  const [limite, setLimite] = useState(MAX_ALERTAS);
  const [repor, setRepor] = useState<Alerta | null>(null);
  const [atualizarCa, setAtualizarCa] = useState<Alerta | null>(null);
  useEffect(() => setLimite(MAX_ALERTAS), [aba, busca]);

  const ordenados = useMemo(() => ordenarAlertas(alertas), [alertas]);
  const contagem = useMemo(() => ({
    TODOS: ordenados.length,
    ESTOQUE: ordenados.filter((a) => a.tipo === 'ESTOQUE').length,
    CA: ordenados.filter((a) => a.tipo === 'CA').length,
  }), [ordenados]);
  const filtrados = useMemo(() => {
    const termos = semAcentoBusca(busca).split(/\s+/).filter(Boolean);
    return ordenados.filter((a) => (aba === 'TODOS' || a.tipo === aba)
      && termos.every((t) => semAcentoBusca([a.descricao, a.referencia, a.ca, a.mensagem].filter(Boolean).join(' ')).includes(t)));
  }, [ordenados, aba, busca]);

  if (!alertas.length) return <div className="vazio">Nenhum alerta no momento.</div>;
  const visiveis = filtrados.slice(0, limite);
  const restantes = filtrados.length - visiveis.length;
  const ABAS: [AbaAlertas, string][] = [['TODOS', 'Todos'], ['ESTOQUE', 'Estoque'], ['CA', 'CA']];

  return (
    <div className="painel-alertas">
      <div className="painel-alertas__ferramentas">
        <div className="alternador" role="tablist" aria-label="Tipo de alerta">
          {ABAS.map(([id, rotulo]) => (
            <button key={id} type="button" role="tab" aria-selected={aba === id} aria-pressed={aba === id} onClick={() => setAba(id)}>
              {rotulo} <span className="contador">{numero(contagem[id])}</span>
            </button>
          ))}
        </div>
        <label className="gaveta-mes__busca painel-alertas__busca">
          <Search size={15} aria-hidden="true" />
          <input type="search" value={busca} onChange={(e) => setBusca(e.target.value)} placeholder="Buscar EPI, código ou CA"
            aria-label="Buscar nos alertas" />
        </label>
      </div>

      {!filtrados.length ? (
        <div className="vazio">
          {busca ? <>Nenhum alerta para “{busca}”. <button type="button" className="link-botao" onClick={() => setBusca('')}>Limpar a busca</button></>
            : `Nenhum alerta de ${aba === 'CA' ? 'CA' : 'estoque'}.`}
        </div>
      ) : (
        <ul className="alertas">
          {visiveis.map((a) => {
            const sev = SEVERIDADE[a.severidade ?? 'MEDIA'];
            const Icone = iconeAlerta(a);
            return (
              <li key={`${a.tipo}-${a.referencia}`} className={`alerta alerta--${a.tipo === 'ESTOQUE' ? 'estoque' : 'ca'} alerta--${sev.classe}`}>
                <Icone size={18} className="alerta__icone" aria-hidden="true" />
                <div className="alerta__texto">
                  <div className="alerta__titulo">
                    <span className={`selo-sev selo-sev--${sev.classe}`}>{sev.rotulo}</span>
                    <strong>{a.descricao ?? a.referencia}</strong>
                  </div>
                  <div className="alerta__detalhe">{detalhe(a)}</div>
                </div>
                {a.epiId != null && (
                  <div className="alerta__acoes">
                    <Link className="btn btn--mini" to={`/estoque?item=${a.epiId}`} title="Abrir o item no estoque">
                      <ExternalLink size={14} /> <span>Abrir</span>
                    </Link>
                    {podeEditar && a.tipo === 'ESTOQUE' && (
                      <button type="button" className="btn btn--mini btn--mini-primario" onClick={() => setRepor(a)}
                        title="Registrar a entrada (reposição) sem sair da Visão Geral">
                        <PackagePlus size={14} /> <span>Repor</span>
                      </button>
                    )}
                    {podeEditar && a.tipo === 'CA' && (
                      <button type="button" className="btn btn--mini btn--mini-primario" onClick={() => setAtualizarCa(a)}
                        title="Atualizar CA e validade sem sair da Visão Geral">
                        <BadgeCheck size={14} /> <span>Atualizar CA</span>
                      </button>
                    )}
                  </div>
                )}
              </li>
            );
          })}
        </ul>
      )}
      <div className="alertas__rodape">
        {restantes > 0 && (
          <button type="button" className="link-botao" onClick={() => setLimite((l) => l + 10)}>
            Mostrar mais {numero(Math.min(10, restantes))} (de {numero(restantes)})
          </button>
        )}
        {aba !== 'CA' && totalEstoque > 0 && <Link to={ROTA_ABAIXO_MINIMO}>Ver no estoque: abaixo do mínimo ({numero(totalEstoque)})</Link>}
        {aba !== 'ESTOQUE' && totalCa > 0 && <Link to={ROTA_CA_VENCENDO}>Ver no estoque: CAs ({numero(totalCa)})</Link>}
      </div>
      <ModalRepor alerta={repor} onFechar={() => setRepor(null)} onSalvo={() => onAtualizado?.()} />
      <ModalAtualizarCa alerta={atualizarCa} onFechar={() => setAtualizarCa(null)} onSalvo={() => onAtualizado?.()} />
    </div>
  );
}
