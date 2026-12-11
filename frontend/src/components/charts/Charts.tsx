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

type PontoTendencia = SerieMensal & { rotulo: string; mesLongo: string; parcial: string | null };

const ultimoDia = (ym: string) => { const [a, m] = ym.split('-').map(Number); return new Date(a, m, 0).getDate(); };
const mesLongo = (ym: string) => {
  const [a, m] = ym.split('-').map(Number);
  const t = new Date(a, m - 1, 1).toLocaleDateString('pt-BR', { month: 'long', year: 'numeric' });
  return t.charAt(0).toUpperCase() + t.slice(1);
};
const temValor = (s: SerieMensal) => s.saidas > 0 || s.entradas > 0 || s.baixas > 0;

/**
 * Limpa a série para o gráfico:
 *  - meses depois do mês atual (período que termina no futuro) não são desenhados;
 *  - meses vazios no FIM da série são cortados (em vez de meio eixo colado no zero), com aviso;
 *  - o 1º e o último mês ganham a marca "parcial" quando o período não cobre o mês inteiro.
 */
export function prepararTendencia(dados: SerieMensal[], inicio?: string, fim?: string) {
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
  const pontos = serie.map((s, i): PontoTendencia => {
    let parcial: string | null = null;
    if (i === 0 && inicio && inicio.slice(0, 7) === s.mes && !inicio.endsWith('-01')) parcial = `a partir de ${dataBr(inicio)}`;
    const corte = fim && fim < hoje ? fim : hoje;
    if (corte.slice(0, 7) === s.mes && Number(corte.slice(8)) < ultimoDia(s.mes)) {
      parcial = parcial ? `${dataBr(inicio)} a ${dataBr(corte)}` : `até ${dataBr(corte)}`;
    }
    return { ...s, rotulo: mesCurto(s.mes), mesLongo: mesLongo(s.mes), parcial };
  });
  return { pontos, avisos };
}

function TooltipTendencia({ active, payload }: TooltipProps<number, string>) {
  if (!active || !payload?.length) return null;
  const p = payload[0].payload as PontoTendencia;
  return (
    <div className="tooltip-grafico" role="status">
      <div className="tooltip-grafico__titulo">{p.mesLongo}</div>
      {p.parcial && <div className="tooltip-grafico__nota">Mês parcial · {p.parcial}</div>}
      {SERIES_TENDENCIA.map((s) => (
        <div key={s.chave} className="tooltip-grafico__linha">
          <span className={`tooltip-grafico__marca ${'tracejado' in s ? 'tooltip-grafico__marca--tracejada' : ''}`} style={{ color: s.cor }} />
          <span>{s.curto}</span>
          <strong>{moeda(p[s.chave])}</strong>
        </div>
      ))}
    </div>
  );
}

/**
 * Tendência mensal em R$ (saídas, entradas, baixas). Linhas retas entre os meses (sem curva suavizada, que
 * inventa vales abaixo de zero e picos entre pontos), eixo Y ancorado em R$ 0, marcador em cada mês e tooltip
 * com as três séries. Passe `inicio`/`fim` do filtro para marcar meses parciais.
 */
export function TendenciaChart({ dados, altura = 280, inicio, fim }: {
  dados: SerieMensal[]; altura?: number; inicio?: string; fim?: string;
}) {
  const celular = useCelular();
  const { pontos, avisos } = useMemo(() => prepararTendencia(dados, inicio, fim), [dados, inicio, fim]);
  const ex = celular ? eixoCelular : eixo;
  if (!pontos.length) return <div className="vazio">Sem movimentação no período.</div>;
  const marcador = (cor: string) => ({ r: 4, fill: cor, stroke: 'var(--surface)', strokeWidth: 2 });
  const ativo = (cor: string) => ({ r: 6, fill: cor, stroke: 'var(--surface)', strokeWidth: 2 });
  return (
    <>
      <ResponsiveContainer width="100%" height={celular ? Math.min(altura, 240) : altura}>
        <ComposedChart data={pontos} margin={{ top: 10, right: celular ? 8 : 14, left: 0, bottom: 0 }}>
          <defs>
            <linearGradient id="gSaida" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="var(--chart-1)" stopOpacity={0.28} />
              <stop offset="100%" stopColor="var(--chart-1)" stopOpacity={0} />
            </linearGradient>
          </defs>
          <CartesianGrid stroke="var(--chart-grid)" vertical={false} />
          <XAxis dataKey="rotulo" {...ex} interval="preserveStartEnd" minTickGap={celular ? 6 : 10} padding={{ left: 8, right: 8 }} />
          <YAxis {...ex} tickFormatter={moedaCurta} width={celular ? 52 : 64} domain={[0, 'auto']} allowDecimals={false} />
          <Tooltip content={<TooltipTendencia />} cursor={{ stroke: 'var(--muted)', strokeDasharray: '3 3' }} wrapperStyle={{ outline: 'none', zIndex: 5 }} />
          <Legend {...legenda(celular)} />
          {SERIES_TENDENCIA.map((s) => s.chave === 'saidas' ? (
            <Area key={s.chave} type="linear" dataKey={s.chave} name={celular ? s.curto : s.nome} stroke={s.cor} strokeWidth={2}
              fill="url(#gSaida)" baseValue={0} dot={marcador(s.cor)} activeDot={ativo(s.cor)} isAnimationActive={false} />
          ) : (
            <Line key={s.chave} type="linear" dataKey={s.chave} name={celular ? s.curto : s.nome} stroke={s.cor} strokeWidth={2}
              strokeDasharray={'tracejado' in s ? s.tracejado : undefined} dot={marcador(s.cor)} activeDot={ativo(s.cor)} isAnimationActive={false} />
          ))}
        </ComposedChart>
      </ResponsiveContainer>
      {avisos.map((a) => <p key={a} className="grafico-aviso"><Info size={13} /> {a}</p>)}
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

/**
 * Rosca de participação com o total no centro e legenda sempre visível (valor + %), sem depender do hover.
 * Fatias abaixo de `limiar` (padrão 4%) vão para "Demais (n)", que expande na legenda.
 * Ao lado do gráfico quando há espaço; embaixo em cartões estreitos/celular.
 */
export function DonutChart({ dados, campo = 'valor', altura = 220, cores, limiar = 0.04, rotuloTotal = 'Total' }: {
  dados: ItemRanking[]; campo?: 'valor' | 'quantidade'; altura?: number; cores?: string[]; limiar?: number; rotuloTotal?: string;
}) {
  const celular = useCelular();
  const [aberto, setAberto] = useState(false);
  const [destaque, setDestaque] = useState<number | null>(null);
  const fmt = campo === 'valor' ? moeda : numero;
  const { total, fatias } = useMemo(() => montarFatias(dados, campo, limiar, cores), [dados, campo, limiar, cores]);
  if (!fatias.length || total === 0) return <div className="vazio">Sem dados no período.</div>;
  const h = celular ? Math.min(altura, 190) : altura;
  const totalTxt = campo === 'valor' && total >= 100_000 ? moedaCurta(total) : fmt(total);
  return (
    <div className="rosca">
      <div className="rosca__grafico" style={{ height: h }}>
        <ResponsiveContainer width="100%" height="100%">
          <PieChart>
            <Pie data={fatias} dataKey="valor" nameKey="nome" innerRadius="64%" outerRadius="94%" paddingAngle={fatias.length > 1 ? 1.5 : 0}
              stroke="var(--surface)" strokeWidth={2} startAngle={90} endAngle={-270} isAnimationActive={false}
              onMouseEnter={(_, i) => setDestaque(i)} onMouseLeave={() => setDestaque(null)}>
              {fatias.map((f, i) => <Cell key={f.nome} fill={f.cor} opacity={destaque == null || destaque === i ? 1 : 0.45} />)}
            </Pie>
            <Tooltip {...tooltipStyle} formatter={(v, n) => [`${fmt(Number(v))} · ${pct(Number(v) / total)}`, n]} />
          </PieChart>
        </ResponsiveContainer>
        <div className="rosca__centro" aria-hidden="true">
          <small>{rotuloTotal}</small>
          <strong title={fmt(total)}>{totalTxt}</strong>
        </div>
      </div>
      <ul className="rosca__legenda" aria-label={`${rotuloTotal}: ${fmt(total)}`}>
        {fatias.map((f, i) => (
          <li key={f.nome} className={destaque === i ? 'ativo' : undefined}
            onMouseEnter={() => setDestaque(i)} onMouseLeave={() => setDestaque(null)}>
            <div className="rosca__item">
              <span className="rosca__cor" style={{ background: f.cor }} />
              {f.grupo ? (
                <button type="button" className="rosca__nome rosca__expandir" aria-expanded={aberto} onClick={() => setAberto((v) => !v)}>
                  {f.nome} <ChevronDown size={14} className={aberto ? 'girado' : undefined} />
                </button>
              ) : <span className="rosca__nome" title={f.nome}>{f.nome}</span>}
              <span className="rosca__pct">{pct(f.pct)}</span>
            </div>
            <div className="rosca__valor">{fmt(f.valor)}</div>
            {f.grupo && aberto && (
              <ul className="rosca__grupo">
                {f.grupo.map((g) => (
                  <li key={g.nome}><span title={g.nome}>{g.nome}</span><span>{fmt(g.valor)} · {pct(g.pct)}</span></li>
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
