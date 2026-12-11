import { useMemo, useState, type ReactNode } from 'react';
import { Link } from 'react-router-dom';
import {
  Area, AreaChart, Bar, BarChart, CartesianGrid, Cell, ComposedChart, Legend, Line, Pie, PieChart,
  ResponsiveContainer, Tooltip, XAxis, YAxis, type TooltipProps,
} from 'recharts';
import { ChevronDown, Info } from 'lucide-react';
import type { ItemRanking, SerieMensal } from '@/types';
import { useCelular } from '@/hooks/useMediaQuery';
import { data as dataBr, hojeISO, mesCurto, moeda, moedaCurta, numero } from '@/utils/format';

export const CORES = ['var(--chart-1)', 'var(--chart-2)', 'var(--chart-3)', 'var(--chart-4)', 'var(--chart-5)',
  '#3f8f66', '#c98f00', '#7a1c16', '#2d6a4f'];

const eixo = { stroke: 'var(--muted)', fontSize: 11, tickLine: false, axisLine: false } as const;
const eixoCelular = { ...eixo, fontSize: 10 } as const;
const tooltipStyle = {
  contentStyle: { background: 'var(--surface)', border: '1px solid var(--border)', borderRadius: 8, fontSize: 12, boxShadow: 'var(--shadow)' },
  labelStyle: { color: 'var(--text)', fontWeight: 600 },
  itemStyle: { color: 'var(--text)' },
  wrapperStyle: { outline: 'none', zIndex: 5 },
};
// texto da legenda na cor de texto (a cor da série fica só no marcador)
const legenda = (celular: boolean) => ({
  iconType: 'circle' as const, wrapperStyle: { fontSize: celular ? 11 : 12, paddingTop: 4 },
  formatter: (v: string) => <span style={{ color: 'var(--text)' }}>{v}</span>,
});
const cortar = (n: string, max: number) => (n.length > max ? n.slice(0, max - 1) + '…' : n);

// ================================================================ Tendência mensal

const SERIES_TENDENCIA = [
  { chave: 'saidas', nome: 'Saídas (entregas)', curto: 'Saídas', cor: 'var(--chart-1)' },
  { chave: 'entradas', nome: 'Entradas (compras)', curto: 'Entradas', cor: 'var(--chart-2)', tracejado: '6 4' },
  { chave: 'baixas', nome: 'Baixas (descartes)', curto: 'Baixas', cor: 'var(--chart-4)' },
] as const;

type PontoTendencia = SerieMensal & {
  rotulo: string; mesLongo: string; parcial: string | null;
  /** mês anterior (variação mês a mês); no 1º mês vem do fim do período anterior, quando contíguo */
  previo: SerieMensal | null;
  /** mesmo mês do período anterior (comparação) */
  ant: SerieMensal | null;
  saidasAnterior: number | null;
};

const ultimoDia = (ym: string) => { const [a, m] = ym.split('-').map(Number); return new Date(a, m, 0).getDate(); };
const mesLongo = (ym: string) => {
  const [a, m] = ym.split('-').map(Number);
  const t = new Date(a, m - 1, 1).toLocaleDateString('pt-BR', { month: 'long', year: 'numeric' });
  return t.charAt(0).toUpperCase() + t.slice(1);
};
const mesAntes = (ym: string) => { const [a, m] = ym.split('-').map(Number); return m === 1 ? `${a - 1}-12` : `${a}-${String(m - 1).padStart(2, '0')}`; };
const temValor = (s: SerieMensal) => s.saidas > 0 || s.entradas > 0 || s.baixas > 0;

/** Variação % de `atual` sobre `base`: null sem base comparável; 'novo' quando a base é zero e o atual não. */
export function variacaoPct(atual: number, base: number | null | undefined): number | 'novo' | null {
  if (base == null) return null;
  if (base === 0) return atual === 0 ? null : 'novo';
  return ((atual - base) / base) * 100;
}

/** Variação em texto neutro (seta + %): mais custo não é necessariamente bom ou ruim. */
export function Variacao({ atual, base, sufixo }: { atual: number; base: number | null | undefined; sufixo?: string }) {
  const v = variacaoPct(atual, base);
  if (v == null) return null;
  const txt = v === 'novo' ? 'novo' : Math.abs(v) < 0.05 ? '= 0%'
    : `${v > 0 ? '▲' : '▼'} ${Math.abs(v).toFixed(Math.abs(v) < 10 ? 1 : 0).replace('.', ',')}%`;
  return <span className="variacao" title={sufixo ? `${txt} ${sufixo}` : undefined}>{txt}{sufixo ? ` ${sufixo}` : ''}</span>;
}

/**
 * Limpa a série para o gráfico:
 *  - meses depois do mês atual (período que termina no futuro) não são desenhados;
 *  - meses vazios no FIM da série são cortados (em vez de meio eixo colado no zero), com aviso;
 *  - o 1º e o último mês ganham a marca "parcial" quando o período não cobre o mês inteiro.
 * `anterior` (opcional) é a mesma quantidade de meses do período anterior, mês i ↔ mês i.
 */
export function prepararTendencia(dados: SerieMensal[], inicio?: string, fim?: string, anterior?: SerieMensal[]) {
  const mesAtual = hojeISO().slice(0, 7);
  const avisos: string[] = [];
  let serie = dados.filter((s) => s.mes <= mesAtual);
  if (serie.length < dados.length) {
    const fut = dados.slice(serie.length);
    avisos.push(`${fut.length === 1 ? 'O mês' : 'Os meses'} ${mesCurto(fut[0].mes)}${fut.length > 1 ? ` a ${mesCurto(fut[fut.length - 1].mes)}` : ''} ainda não ${fut.length === 1 ? 'começou' : 'começaram'} e não ${fut.length === 1 ? 'aparece' : 'aparecem'} no gráfico.`);
  }
  let ultimo = -1;
  serie.forEach((s, i) => { if (temValor(s)) ultimo = i; });
  if (ultimo === -1) return { pontos: [] as PontoTendencia[], avisos };
  if (ultimo < serie.length - 1) {
    const vazios = serie.slice(ultimo + 1);
    avisos.push(`Sem movimentação ${vazios.length === 1 ? `em ${mesCurto(vazios[0].mes)}` : `de ${mesCurto(vazios[0].mes)} a ${mesCurto(vazios[vazios.length - 1].mes)}`}${vazios[vazios.length - 1].mes === mesAtual ? ' (até hoje)' : ''}.`);
    serie = serie.slice(0, ultimo + 1);
  }
  const hoje = hojeISO();
  const fimAnterior = anterior?.length ? anterior[anterior.length - 1] : null;
  const pontos = serie.map((s, i): PontoTendencia => {
    let parcial: string | null = null;
    if (i === 0 && inicio && inicio.slice(0, 7) === s.mes && !inicio.endsWith('-01')) parcial = `a partir de ${dataBr(inicio)}`;
    const corte = fim && fim < hoje ? fim : hoje;
    if (corte.slice(0, 7) === s.mes && Number(corte.slice(8)) < ultimoDia(s.mes)) {
      parcial = parcial ? `${dataBr(inicio)} a ${dataBr(corte)}` : `até ${dataBr(corte)}`;
    }
    const previo = i > 0 ? serie[i - 1] : fimAnterior && fimAnterior.mes === mesAntes(s.mes) ? fimAnterior : null;
    const ant = anterior?.[i] ?? null;
    return { ...s, rotulo: mesCurto(s.mes), mesLongo: mesLongo(s.mes), parcial, previo, ant, saidasAnterior: ant ? ant.saidas : null };
  });
  return { pontos, avisos };
}

function TooltipTendencia({ active, payload, comparar, clicavel }: TooltipProps<number, string> & { comparar?: boolean; clicavel?: boolean }) {
  if (!active || !payload?.length) return null;
  const p = payload[0].payload as PontoTendencia;
  return (
    <div className="tooltip-grafico tooltip-grafico--rico" role="status">
      <div className="tooltip-grafico__titulo">{p.mesLongo}</div>
      {p.parcial && <div className="tooltip-grafico__nota">Mês parcial · {p.parcial}</div>}
      {SERIES_TENDENCIA.map((s) => (
        <div key={s.chave} className="tooltip-grafico__linha">
          <span className={`tooltip-grafico__marca ${'tracejado' in s ? 'tooltip-grafico__marca--tracejada' : ''}`} style={{ color: s.cor }} />
          <span>{s.curto}</span>
          <strong>{moeda(p[s.chave])}</strong>
          <Variacao atual={p[s.chave]} base={p.previo?.[s.chave]} />
        </div>
      ))}
      {p.previo && <div className="tooltip-grafico__nota tooltip-grafico__nota--rodape">Variação sobre {mesCurto(p.previo.mes)}</div>}
      {comparar && p.ant && (
        <div className="tooltip-grafico__bloco">
          <div className="tooltip-grafico__linha">
            <span className="tooltip-grafico__marca tooltip-grafico__marca--pontilhada" style={{ color: 'var(--muted)' }} />
            <span>Saídas em {mesCurto(p.ant.mes)}</span>
            <strong>{moeda(p.ant.saidas)}</strong>
            <span />
          </div>
          <div className="tooltip-grafico__nota">
            Período anterior: <Variacao atual={p.saidas} base={p.ant.saidas} />
            {variacaoPct(p.saidas, p.ant.saidas) == null && ' sem base de comparação'}
          </div>
        </div>
      )}
      {clicavel && <div className="tooltip-grafico__acao">Clique para ver as movimentações</div>}
    </div>
  );
}

/** Tabela da tendência (alternativa acessível ao gráfico): mês × saídas × entradas × baixas. */
function TabelaTendencia({ pontos, comparar, onMesClick }: {
  pontos: PontoTendencia[]; comparar?: boolean; onMesClick?: (mes: string) => void;
}) {
  const tot = (k: 'saidas' | 'entradas' | 'baixas') => pontos.reduce((s, p) => s + p[k], 0);
  const totAnt = pontos.reduce((s, p) => s + (p.saidasAnterior ?? 0), 0);
  const comAnt = comparar && pontos.some((p) => p.ant);
  return (
    <div className="tabela-wrap tabela-tendencia">
      <table>
        <thead>
          <tr>
            <th scope="col">Mês</th>
            {SERIES_TENDENCIA.map((s) => <th key={s.chave} scope="col" className="num">{s.curto}</th>)}
            {comAnt && <th scope="col" className="num" title="Saídas no mesmo mês do período anterior">Saídas ant.</th>}
            {comAnt && <th scope="col" className="num">Var.</th>}
          </tr>
        </thead>
        <tbody>
          {pontos.map((p) => (
            <tr key={p.mes}>
              <th scope="row">
                {onMesClick ? (
                  <button type="button" className="link-botao" onClick={() => onMesClick(p.mes)} title="Ver as movimentações do mês">
                    {p.rotulo}
                  </button>
                ) : p.rotulo}
                {p.parcial && <span className="tabela-tendencia__parcial" title={`Mês parcial · ${p.parcial}`}>parcial</span>}
              </th>
              {SERIES_TENDENCIA.map((s) => <td key={s.chave} className="num">{moeda(p[s.chave])}</td>)}
              {comAnt && <td className="num">{p.ant ? `${moeda(p.ant.saidas)} (${mesCurto(p.ant.mes)})` : '—'}</td>}
              {comAnt && <td className="num"><Variacao atual={p.saidas} base={p.saidasAnterior} /></td>}
            </tr>
          ))}
        </tbody>
        <tfoot>
          <tr>
            <th scope="row">Total</th>
            {SERIES_TENDENCIA.map((s) => <td key={s.chave} className="num"><strong>{moeda(tot(s.chave))}</strong></td>)}
            {comAnt && <td className="num"><strong>{moeda(totAnt)}</strong></td>}
            {comAnt && <td className="num"><Variacao atual={tot('saidas')} base={totAnt} /></td>}
          </tr>
        </tfoot>
      </table>
    </div>
  );
}

/**
 * Tendência mensal em R$ (saídas, entradas, baixas). Linhas retas entre os meses (sem curva suavizada, que
 * inventa vales abaixo de zero e picos entre pontos), eixo Y ancorado em R$ 0, marcador em cada mês e tooltip
 * com as três séries e a variação sobre o mês anterior. Passe `inicio`/`fim` do filtro para marcar meses parciais.
 *  - `anterior` + `comparar`: sobrepõe as saídas do período anterior (pontilhado), mês i ↔ mês i;
 *  - `onMesClick`: clique num mês (ou no mês da tabela) para detalhar;
 *  - `visao="tabela"`: mostra a tabela no lugar do gráfico.
 */
export function TendenciaChart({ dados, altura = 280, inicio, fim, anterior, comparar, onMesClick, visao = 'grafico' }: {
  dados: SerieMensal[]; altura?: number; inicio?: string; fim?: string;
  anterior?: SerieMensal[]; comparar?: boolean; onMesClick?: (mes: string) => void; visao?: 'grafico' | 'tabela';
}) {
  const celular = useCelular();
  const { pontos, avisos } = useMemo(() => prepararTendencia(dados, inicio, fim, anterior), [dados, inicio, fim, anterior]);
  const ex = celular ? eixoCelular : eixo;
  if (!pontos.length) return <div className="vazio">Sem movimentação no período.</div>;
  const mostrarAnterior = !!comparar && pontos.some((p) => p.ant);
  const marcador = (cor: string) => ({ r: 4, fill: cor, stroke: 'var(--surface)', strokeWidth: 2 });
  const ativo = (cor: string) => ({ r: 6, fill: cor, stroke: 'var(--surface)', strokeWidth: 2 });
  const rodape = (
    <>
      {avisos.map((a) => <p key={a} className="grafico-aviso"><Info size={13} /> {a}</p>)}
      {comparar && !pontos.some((p) => p.ant) && <p className="grafico-aviso"><Info size={13} /> Sem dados do período anterior para comparar.</p>}
    </>
  );
  if (visao === 'tabela') return <><TabelaTendencia pontos={pontos} comparar={comparar} onMesClick={onMesClick} />{rodape}</>;
  return (
    <>
      <div className={onMesClick ? 'grafico-clicavel' : undefined}>
        <ResponsiveContainer width="100%" height={celular ? Math.min(altura, 240) : altura}>
          <ComposedChart data={pontos} margin={{ top: 10, right: celular ? 8 : 14, left: 0, bottom: 0 }}
            onClick={onMesClick ? (st) => {
              const p = st?.activePayload?.[0]?.payload as PontoTendencia | undefined;
              if (p) onMesClick(p.mes);
            } : undefined}>
            <defs>
              <linearGradient id="gSaida" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stopColor="var(--chart-1)" stopOpacity={0.28} />
                <stop offset="100%" stopColor="var(--chart-1)" stopOpacity={0} />
              </linearGradient>
            </defs>
            <CartesianGrid stroke="var(--chart-grid)" vertical={false} />
            <XAxis dataKey="rotulo" {...ex} interval="preserveStartEnd" minTickGap={celular ? 6 : 10} padding={{ left: 8, right: 8 }} />
            <YAxis {...ex} tickFormatter={moedaCurta} width={celular ? 52 : 64} domain={[0, 'auto']} allowDecimals={false} />
            <Tooltip content={<TooltipTendencia comparar={mostrarAnterior} clicavel={!!onMesClick} />}
              cursor={{ stroke: 'var(--muted)', strokeDasharray: '3 3' }} wrapperStyle={{ outline: 'none', zIndex: 5 }} />
            <Legend {...legenda(celular)} />
            {SERIES_TENDENCIA.map((s) => s.chave === 'saidas' ? (
              <Area key={s.chave} type="linear" dataKey={s.chave} name={celular ? s.curto : s.nome} stroke={s.cor} strokeWidth={2}
                fill="url(#gSaida)" baseValue={0} dot={marcador(s.cor)} activeDot={ativo(s.cor)} isAnimationActive={false} />
            ) : (
              <Line key={s.chave} type="linear" dataKey={s.chave} name={celular ? s.curto : s.nome} stroke={s.cor} strokeWidth={2}
                strokeDasharray={'tracejado' in s ? s.tracejado : undefined} dot={marcador(s.cor)} activeDot={ativo(s.cor)} isAnimationActive={false} />
            ))}
            {mostrarAnterior && (
              <Line type="linear" dataKey="saidasAnterior" name={celular ? 'Saídas (anterior)' : 'Saídas · período anterior'}
                stroke="var(--muted)" strokeWidth={2} strokeDasharray="2 4"
                dot={{ r: 3, fill: 'var(--surface)', stroke: 'var(--muted)', strokeWidth: 2 }}
                activeDot={{ r: 5, fill: 'var(--surface)', stroke: 'var(--muted)', strokeWidth: 2 }} isAnimationActive={false} />
            )}
          </ComposedChart>
        </ResponsiveContainer>
      </div>
      {rodape}
    </>
  );
}

/** Barras horizontais para rankings (Top EPIs, funcionários, fornecedores...). */
export function RankingChart({ dados, campo = 'valor', altura }: {
  dados: ItemRanking[]; campo?: 'valor' | 'quantidade'; altura?: number;
}) {
  const celular = useCelular();
  const h = altura ?? Math.max(160, dados.length * (celular ? 30 : 34));
  const fmt = campo === 'valor' ? moeda : numero;
  const ex = celular ? eixoCelular : eixo;
  if (!dados.length) return <div className="vazio">Sem dados no período.</div>;
  return (
    <ResponsiveContainer width="100%" height={h}>
      <BarChart data={dados} layout="vertical" margin={{ top: 0, right: celular ? 8 : 16, left: 0, bottom: 0 }}>
        <CartesianGrid stroke="var(--chart-grid)" horizontal={false} />
        <XAxis type="number" {...ex} tickFormatter={campo === 'valor' ? moedaCurta : numero} />
        <YAxis type="category" dataKey="nome" {...ex} width={celular ? 112 : 170}
          tickFormatter={(n: string) => cortar(n, celular ? 16 : 24)} />
        <Tooltip {...tooltipStyle} formatter={(v) => fmt(Number(v))} cursor={{ fill: 'var(--surface-2)' }} />
        <Bar dataKey={campo} name={campo === 'valor' ? 'Valor' : 'Quantidade'} fill="var(--chart-1)" radius={[0, 6, 6, 0]} barSize={celular ? 16 : 18} />
      </BarChart>
    </ResponsiveContainer>
  );
}

// ================================================================ Rosca

/** Paleta categórica (tokens --cat-*): 5 cores em ordem fixa + neutro para o grupo "Demais". */
export const CORES_CATEGORIAS = ['var(--cat-1)', 'var(--cat-2)', 'var(--cat-3)', 'var(--cat-4)', 'var(--cat-5)'];
const COR_DEMAIS = 'var(--cat-outros)';

interface Fatia { nome: string; valor: number; pct: number; cor: string; grupo?: Fatia[] }

const pct = (v: number) => {
  const p = v * 100;
  return p > 0 && p < 1 ? '<1%' : `${p.toFixed(p < 10 ? 1 : 0).replace('.', ',')}%`;
};

/**
 * Monta as fatias: ordena por valor, mantém até 5 com participação ≥ `limiar` e junta o resto em
 * "Demais (n)" (cinza, expansível na legenda). Com `cores` próprias (ex.: status) não agrupa.
 */
export function montarFatias(dados: ItemRanking[], campo: 'valor' | 'quantidade', limiar: number, cores?: string[]) {
  // a cor própria segue a posição ORIGINAL do item (antes de descartar os zerados), senão uma fatia
  // zerada desloca as cores das seguintes (ex.: "Sem registro" herdaria o vermelho de "Não entregues")
  const itens = dados.map((d, i) => ({ nome: d.nome || 'Sem categoria', valor: Number(d[campo]) || 0, ordem: i }))
    .filter((d) => d.valor > 0);
  const total = itens.reduce((s, d) => s + d.valor, 0);
  if (cores) return { total, fatias: itens.map(({ ordem, ...d }): Fatia => ({ ...d, pct: d.valor / total, cor: cores[ordem % cores.length] })) };
  itens.sort((a, b) => b.valor - a.valor);
  let principais = itens.filter((d, i) => i < CORES_CATEGORIAS.length && d.valor / total >= limiar);
  let resto = itens.slice(principais.length);
  if (resto.length === 1 && principais.length < CORES_CATEGORIAS.length) { principais = itens; resto = []; } // 1 só não vira grupo
  const fatias: Fatia[] = principais.map((d, i) => ({ ...d, pct: d.valor / total, cor: CORES_CATEGORIAS[i] }));
  if (resto.length) {
    const v = resto.reduce((s, d) => s + d.valor, 0);
    fatias.push({
      nome: resto.length === 1 ? resto[0].nome : `Demais (${resto.length})`, valor: v, pct: v / total, cor: COR_DEMAIS,
      grupo: resto.length > 1 ? resto.map((d) => ({ ...d, pct: d.valor / total, cor: COR_DEMAIS })) : undefined,
    });
  }
  return { total, fatias };
}

function TooltipRosca({ active, payload, total, fmt, valorAnterior, clicavel }: TooltipProps<number, string> & {
  total: number; fmt: (v: number) => string; valorAnterior?: (f: Fatia) => number | null; clicavel?: boolean;
}) {
  if (!active || !payload?.length) return null;
  const f = payload[0].payload as Fatia;
  const base = valorAnterior?.(f);
  return (
    <div className="tooltip-grafico tooltip-grafico--rico" role="status">
      <div className="tooltip-grafico__titulo">{f.nome}</div>
      <div className="tooltip-grafico__linha">
        <span className="tooltip-grafico__ponto" style={{ background: f.cor }} />
        <span>Valor</span>
        <strong>{fmt(f.valor)}</strong>
        <span />
      </div>
      <div className="tooltip-grafico__linha">
        <span />
        <span>Do total</span>
        <strong>{pct(f.valor / total)}</strong>
        <span />
      </div>
      {valorAnterior && (
        <div className="tooltip-grafico__linha">
          <span />
          <span>Anterior</span>
          <strong>{base != null ? fmt(base) : '—'}</strong>
          <Variacao atual={f.valor} base={base} />
        </div>
      )}
      {clicavel && (
        <div className="tooltip-grafico__acao">{f.grupo ? 'Clique para listar as categorias' : 'Clique para filtrar a página'}</div>
      )}
    </div>
  );
}

/**
 * Rosca de participação com o total no centro e legenda sempre visível (valor + %), sem depender do hover.
 * Fatias abaixo de `limiar` (padrão 4%) vão para "Demais (n)", que expande na legenda.
 * Ao lado do gráfico quando há espaço; embaixo em cartões estreitos/celular.
 *  - `onSelecionar` torna fatias e legenda clicáveis (filtro cruzado); `selecionado` destaca uma fatia
 *    (clicar de novo nela chama `onSelecionar(null)`);
 *  - `anterior` (mesmo formato, período anterior) acrescenta a variação no tooltip.
 */
export function DonutChart({ dados, campo = 'valor', altura = 220, cores, limiar = 0.04, rotuloTotal = 'Total',
  onSelecionar, selecionado, anterior }: {
  dados: ItemRanking[]; campo?: 'valor' | 'quantidade'; altura?: number; cores?: string[]; limiar?: number; rotuloTotal?: string;
  onSelecionar?: (nome: string | null) => void; selecionado?: string | null; anterior?: ItemRanking[];
}) {
  const celular = useCelular();
  const [abertoManual, setAberto] = useState(false);
  const [destaque, setDestaque] = useState<number | null>(null);
  const fmt = campo === 'valor' ? moeda : numero;
  const { total, fatias } = useMemo(() => montarFatias(dados, campo, limiar, cores), [dados, campo, limiar, cores]);
  const valorAnterior = useMemo(() => {
    if (!anterior) return undefined;
    const mapa = new Map(anterior.map((a) => [a.nome || 'Sem categoria', Number(a[campo]) || 0]));
    return (f: Fatia): number => (f.grupo ?? [f]).reduce((s, g) => s + (mapa.get(g.nome) ?? 0), 0);
  }, [anterior, campo]);
  if (!fatias.length || total === 0) return <div className="vazio">Sem dados no período.</div>;
  const h = celular ? Math.min(altura, 190) : altura;
  const totalTxt = campo === 'valor' && total >= 100_000 ? moedaCurta(total) : fmt(total);
  // a categoria selecionada pode estar dentro de "Demais": a fatia do grupo fica destacada e o grupo aberto
  const idxSel = selecionado == null ? -1 : fatias.findIndex((f) => f.nome === selecionado || f.grupo?.some((g) => g.nome === selecionado));
  const aberto = abertoManual || (idxSel >= 0 && !!fatias[idxSel].grupo);
  const opacidade = (i: number) => {
    if (destaque != null) return destaque === i ? 1 : 0.45;
    if (idxSel >= 0) return idxSel === i ? 1 : 0.3;
    return 1;
  };
  const escolher = (f: Fatia) => {
    if (!onSelecionar) return;
    if (f.grupo) { setAberto((v) => !v); return; }
    onSelecionar(f.nome === selecionado ? null : f.nome);
  };
  return (
    <div className={`rosca ${onSelecionar ? 'rosca--clicavel' : ''}`}>
      <div className="rosca__grafico" style={{ height: h }}>
        <ResponsiveContainer width="100%" height="100%">
          <PieChart>
            <Pie data={fatias} dataKey="valor" nameKey="nome" innerRadius="64%" outerRadius="94%" paddingAngle={fatias.length > 1 ? 1.5 : 0}
              stroke="var(--surface)" strokeWidth={2} startAngle={90} endAngle={-270} isAnimationActive={false}
              onMouseEnter={(_, i) => setDestaque(i)} onMouseLeave={() => setDestaque(null)}
              onClick={onSelecionar ? (_, i) => escolher(fatias[i]) : undefined}>
              {fatias.map((f, i) => <Cell key={f.nome} fill={f.cor} opacity={opacidade(i)} />)}
            </Pie>
            <Tooltip content={<TooltipRosca total={total} fmt={fmt} valorAnterior={valorAnterior} clicavel={!!onSelecionar} />}
              wrapperStyle={{ outline: 'none', zIndex: 5 }} />
          </PieChart>
        </ResponsiveContainer>
        <div className="rosca__centro" aria-hidden="true">
          <small>{rotuloTotal}</small>
          <strong title={fmt(total)}>{totalTxt}</strong>
        </div>
      </div>
      <ul className="rosca__legenda" aria-label={`${rotuloTotal}: ${fmt(total)}`}>
        {fatias.map((f, i) => (
          <li key={f.nome} className={[destaque === i && 'ativo', idxSel === i && 'selecionado', idxSel >= 0 && idxSel !== i && 'esmaecido'].filter(Boolean).join(' ') || undefined}
            onMouseEnter={() => setDestaque(i)} onMouseLeave={() => setDestaque(null)}>
            <div className="rosca__item">
              <span className="rosca__cor" style={{ background: f.cor }} />
              {f.grupo ? (
                <button type="button" className="rosca__nome rosca__expandir" aria-expanded={aberto} onClick={() => setAberto((v) => !v)}>
                  {f.nome} <ChevronDown size={14} className={aberto ? 'girado' : undefined} />
                </button>
              ) : onSelecionar ? (
                <button type="button" className="rosca__nome rosca__filtrar" aria-pressed={selecionado === f.nome} title={selecionado === f.nome ? 'Remover o filtro' : `Filtrar por ${f.nome}`}
                  onClick={() => escolher(f)}>{f.nome}</button>
              ) : <span className="rosca__nome" title={f.nome}>{f.nome}</span>}
              <span className="rosca__pct">{pct(f.pct)}</span>
            </div>
            <div className="rosca__valor">{fmt(f.valor)}</div>
            {f.grupo && aberto && (
              <ul className="rosca__grupo">
                {f.grupo.map((g) => (
                  <li key={g.nome} className={selecionado === g.nome ? 'selecionado' : undefined}>
                    {onSelecionar ? (
                      <button type="button" className="rosca__filtrar" aria-pressed={selecionado === g.nome} title={selecionado === g.nome ? 'Remover o filtro' : `Filtrar por ${g.nome}`}
                        onClick={() => onSelecionar(selecionado === g.nome ? null : g.nome)}>{g.nome}</button>
                    ) : <span title={g.nome}>{g.nome}</span>}
                    <span>{fmt(g.valor)} · {pct(g.pct)}</span>
                  </li>
                ))}
              </ul>
            )}
          </li>
        ))}
      </ul>
    </div>
  );
}

// ================================================================ Ranking em lista (Top N)

/**
 * Ranking legível: nome completo acima da barra (sem truncar variações de tamanho/numeração),
 * barra limpa e o valor em R$ na ponta direita. `link` torna cada linha navegável.
 */
export function RankingLista({ dados, campo = 'valor', link, rodapeItem }: {
  dados: ItemRanking[]; campo?: 'valor' | 'quantidade';
  link?: (d: ItemRanking) => string; rodapeItem?: (d: ItemRanking, participacao: number) => ReactNode;
}) {
  const fmt = campo === 'valor' ? moeda : numero;
  const itens = dados.filter((d) => (Number(d[campo]) || 0) > 0);
  if (!itens.length) return <div className="vazio">Sem dados no período.</div>;
  const max = Math.max(...itens.map((d) => Number(d[campo]) || 0));
  const total = itens.reduce((s, d) => s + (Number(d[campo]) || 0), 0);
  return (
    <ol className="ranking">
      {itens.map((d, i) => {
        const v = Number(d[campo]) || 0;
        const corpo = (
          <>
            <div className="ranking__topo">
              <span className="ranking__pos">{i + 1}</span>
              <span className="ranking__nome">{d.nome}</span>
            </div>
            <div className="ranking__linha">
              <div className="ranking__trilho"><div className="ranking__barra" style={{ width: `${Math.max(2, (v / max) * 100)}%` }} /></div>
              <span className="ranking__valor">{fmt(v)}</span>
            </div>
            {rodapeItem && <div className="ranking__rodape">{rodapeItem(d, v / total)}</div>}
          </>
        );
        return (
          <li key={d.id ?? d.nome}>
            {link ? <Link to={link(d)} className="ranking__item ranking__item--link" title={`${d.nome}: ${fmt(v)}`}>{corpo}</Link>
              : <div className="ranking__item" title={`${d.nome}: ${fmt(v)}`}>{corpo}</div>}
          </li>
        );
      })}
    </ol>
  );
}

export { pct as percentual };

/** Linhas mensais genéricas (usado na Gestão de Frotas). */
export function LinhasMensaisChart<T extends { mes: string }>({ dados, series, formato = 'moeda', altura = 280 }: {
  dados: T[];
  series: { chave: keyof T & string; nome: string; cor: string; tracejado?: boolean }[];
  formato?: 'moeda' | 'numero';
  altura?: number;
}) {
  const celular = useCelular();
  const d = dados.map((s) => ({ ...s, mes: mesCurto(s.mes) }));
  const fmt = formato === 'moeda' ? moeda : numero;
  const ex = celular ? eixoCelular : eixo;
  if (!dados.length) return <div className="vazio">Sem dados no período.</div>;
  return (
    <ResponsiveContainer width="100%" height={celular ? Math.min(altura, 240) : altura}>
      <AreaChart data={d} margin={{ top: 8, right: celular ? 4 : 8, left: 0, bottom: 0 }}>
        <CartesianGrid stroke="var(--chart-grid)" vertical={false} />
        <XAxis dataKey="mes" {...ex} interval="preserveStartEnd" minTickGap={celular ? 6 : 10} />
        <YAxis {...ex} width={celular ? 52 : 64} tickFormatter={formato === 'moeda' ? moedaCurta : numero} />
        <Tooltip {...tooltipStyle} formatter={(v) => fmt(Number(v))} />
        <Legend {...legenda(celular)} />
        {series.map((s, i) => (
          <Area key={s.chave} type="monotone" dataKey={s.chave} name={s.nome} stroke={s.cor} strokeWidth={2.2}
            fill={i === 0 ? s.cor : 'none'} fillOpacity={0.15} strokeDasharray={s.tracejado ? '5 4' : undefined} activeDot={{ r: 5 }} />
        ))}
      </AreaChart>
    </ResponsiveContainer>
  );
}

/** Colunas mensais de quantidade (entradas x saídas). */
export function ColunasMensaisChart({ dados, altura = 260 }: { dados: SerieMensal[]; altura?: number }) {
  const celular = useCelular();
  const d = dados.map((s) => ({ ...s, mes: mesCurto(s.mes) }));
  const ex = celular ? eixoCelular : eixo;
  return (
    <ResponsiveContainer width="100%" height={celular ? Math.min(altura, 230) : altura}>
      <BarChart data={d} margin={{ top: 8, right: celular ? 4 : 8, left: 0, bottom: 0 }}>
        <CartesianGrid stroke="var(--chart-grid)" vertical={false} />
        <XAxis dataKey="mes" {...ex} interval="preserveStartEnd" minTickGap={celular ? 6 : 10} />
        <YAxis {...ex} width={celular ? 34 : 40} />
        <Tooltip {...tooltipStyle} cursor={{ fill: 'var(--surface-2)' }} />
        <Legend {...legenda(celular)} />
        <Bar dataKey="qtdEntradas" name="Unid. entradas" fill="var(--chart-2)" radius={[4, 4, 0, 0]} />
        <Bar dataKey="qtdSaidas" name="Unid. entregues" fill="var(--chart-1)" radius={[4, 4, 0, 0]} />
      </BarChart>
    </ResponsiveContainer>
  );
}
