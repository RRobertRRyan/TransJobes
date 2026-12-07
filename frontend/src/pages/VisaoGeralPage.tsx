import { useState } from 'react';
import { Link } from 'react-router-dom';
import {
  BadgeCheck, CalendarClock, DollarSign, ExternalLink, PackageCheck, PackagePlus, PackageX, ShieldAlert,
  ShieldX, TriangleAlert, Users, Warehouse,
} from 'lucide-react';
import { dashboardApi } from '@/api/services';
import { useCarregar } from '@/hooks/useCarregar';
import { useAuth } from '@/context/AuthContext';
import KpiCard from '@/components/ui/KpiCard';
import Card from '@/components/ui/Card';
import PeriodoFiltro, { periodoPadrao } from '@/components/ui/PeriodoFiltro';
import { DonutChart, RankingLista, TendenciaChart, percentual } from '@/components/charts/Charts';
import type { Alerta, SeveridadeAlerta } from '@/types';
import { data, hojeISO, moeda, numero } from '@/utils/format';

/** Rotas de destino dos indicadores e alertas (a tela de Estoque entende esses parâmetros). */
export const ROTA_ABAIXO_MINIMO = '/estoque?status=ABAIXO_MINIMO';
export const ROTA_CA_VENCENDO = '/estoque?ca=vencendo';
const MAX_ALERTAS = 6;

/** Visão Geral (Resumo Executivo): 6 KPIs + tendência. Tela de entrada para "bater o olho". */
export default function VisaoGeralPage() {
  const [periodo, setPeriodo] = useState(periodoPadrao);
  const { dados: d, erro } = useCarregar(() => dashboardApi.visaoGeral(periodo), [periodo]);

  return (
    <>
      <div className="card filtros">
        <PeriodoFiltro valor={periodo} onChange={setPeriodo} />
      </div>
      {erro && <div className="alerta alerta--estoque">{erro}</div>}
      {d && (
        <>
          <div className="kpis">
            <KpiCard rotulo="Valor em estoque" valor={moeda(d.valorEmEstoque)} icone={Warehouse}
              rodape="Saldo atual × valor unitário" />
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
              cor="var(--danger)" rodape="Precisam de reposição"
              para={d.episAbaixoMinimo ? ROTA_ABAIXO_MINIMO : undefined} acao="Ver itens" />
            <KpiCard rotulo="CAs vencidos / a vencer" valor={numero(d.casVencendo90Dias)} icone={BadgeCheck}
              cor="var(--warn)" rodape="Vencidos ou nos próximos 90 dias"
              para={d.casVencendo90Dias ? ROTA_CA_VENCENDO : undefined} acao="Ver CAs" />
          </div>

          <div className="grade-2">
            <Card titulo="Tendência mensal" subtitulo="Valor das saídas, entradas e baixas (R$)">
              <TendenciaChart dados={d.tendencia} inicio={periodo.inicio} fim={periodo.fim} />
            </Card>
            <Card titulo="Custo por categoria" subtitulo="Entregas no período">
              <DonutChart dados={d.custoPorCategoria} rotuloTotal="Total entregue" />
            </Card>
          </div>

          <div className="grade-2-igual">
            <Card titulo="Top 5 EPIs por custo" subtitulo="Entregas no período">
              <RankingLista dados={d.topEpis}
                link={(i) => (i.id ? `/estoque?item=${i.id}` : '/estoque')}
                rodapeItem={(i, p) => `${numero(i.quantidade)} ${i.quantidade === 1 ? 'unidade' : 'unidades'} · ${percentual(p)} do top 5`} />
            </Card>
            <Card titulo="Alertas" subtitulo="Do mais crítico para o menos crítico">
              <PainelAlertas alertas={d.alertas} totalEstoque={d.episAbaixoMinimo} totalCa={d.casVencendo90Dias} />
            </Card>
          </div>
        </>
      )}
    </>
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

export function PainelAlertas({ alertas, totalEstoque, totalCa }: { alertas: Alerta[]; totalEstoque: number; totalCa: number }) {
  const { podeEditar } = useAuth();
  if (!alertas.length) return <div className="vazio">Nenhum alerta no momento.</div>;
  const visiveis = ordenarAlertas(alertas).slice(0, MAX_ALERTAS);
  const vistosEstoque = visiveis.filter((a) => a.tipo === 'ESTOQUE').length;
  const vistosCa = visiveis.length - vistosEstoque;

  return (
    <>
      <ul className="alertas">
        {visiveis.map((a) => {
          const sev = SEVERIDADE[a.severidade ?? 'MEDIA'];
          const Icone = iconeAlerta(a);
          const deficit = Math.max(1, (a.minimo ?? 0) - (a.saldo ?? 0));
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
                    <Link className="btn btn--mini btn--mini-primario" to={`/entradas?novo=1&epi=${a.epiId}&qtd=${deficit}`}
                      title={`Registrar entrada (reposição de ${deficit} un.)`}>
                      <PackagePlus size={14} /> <span>Repor</span>
                    </Link>
                  )}
                  {podeEditar && a.tipo === 'CA' && (
                    <Link className="btn btn--mini btn--mini-primario" to={`/estoque?editar=${a.epiId}`} title="Atualizar CA e validade">
                      <BadgeCheck size={14} /> <span>Atualizar CA</span>
                    </Link>
                  )}
                </div>
              )}
            </li>
          );
        })}
      </ul>
      {(totalEstoque > vistosEstoque || totalCa > vistosCa) && (
        <div className="alertas__rodape">
          {totalEstoque > vistosEstoque && <Link to={ROTA_ABAIXO_MINIMO}>Ver todos abaixo do mínimo ({numero(totalEstoque)})</Link>}
          {totalCa > vistosCa && <Link to={ROTA_CA_VENCENDO}>Ver todos os CAs ({numero(totalCa)})</Link>}
        </div>
      )}
    </>
  );
}
