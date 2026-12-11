import { useMemo, useState } from 'react';
import { BadgeCheck, CalendarClock, Fuel, Gauge, Truck, Wrench } from 'lucide-react';
import { frotaDashboardApi, veiculoApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { useCarregar } from '@/hooks/useCarregar';
import { useAuth } from '@/context/AuthContext';
import { useToast } from '@/components/ui/Toast';
import KpiCard from '@/components/ui/KpiCard';
import Card from '@/components/ui/Card';
import DataTable from '@/components/ui/DataTable';
import { Campo } from '@/components/ui/Modal';
import PeriodoFiltro, { periodoPadrao } from '@/components/ui/PeriodoFiltro';
import { DonutChart, LinhasMensaisChart, RankingChart } from '@/components/charts/Charts';
import { REVISAO_LABEL, STATUS_OS_LABEL, type StatusOS, type StatusRevisao, type Trabalhado } from '@/types/frota';
import { medida, mesCurto, mesExtenso, mesSeguinte, moeda, numero } from '@/utils/format';

/** Cores fixas por status (a rosca descarta fatias zeradas, mas mantém o índice da cor). */
const DIARIO_CORES = ['var(--chart-1)', 'var(--danger)', 'var(--cat-outros)'];

/** Indicadores de Frota & OS — equivalente ao painel da planilha "Gestão de Frotas". */
export default function PainelFrotaPage() {
  const { podeFrota } = useAuth();
  const avisar = useToast();
  const [periodo, setPeriodo] = useState(periodoPadrao);
  const [tipo, setTipo] = useState('');
  const painel = useCarregar(() => frotaDashboardApi.painel({ ...periodo, tipo }), [periodo, tipo]);
  const ativos = useCarregar(() => veiculoApi.listar({ ativo: true, tipo: tipo || undefined }), [tipo]);
  const d = painel.dados;

  // meses da grade de diários: os meses do período (até 12)
  const meses = useMemo(() => {
    const out: string[] = [];
    let [a, m] = periodo.inicio.split('-').map(Number);
    const [af, mf] = periodo.fim.split('-').map(Number);
    while (a < af || (a === af && m <= mf)) {
      out.push(`${a}-${String(m).padStart(2, '0')}`);
      m += 1;
      if (m > 12) { m = 1; a += 1; }
    }
    return out.slice(-12);
  }, [periodo]);

  async function alternarDiario(veiculoId: number, mes: string, atual: boolean | undefined) {
    try {
      await veiculoApi.marcarDiario(veiculoId, mes, !atual);
      ativos.recarregar(); painel.recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    }
  }

  return (
    <>
      <div className="card filtros">
        <PeriodoFiltro valor={periodo} onChange={setPeriodo} />
        <Campo label="Tipo">
          <select value={tipo} onChange={(e) => setTipo(e.target.value)}>
            <option value="">Veículos e máquinas</option>
            <option value="VEICULO">Somente veículos</option>
            <option value="MAQUINA">Somente máquinas</option>
          </select>
        </Campo>
      </div>
      {painel.erro && <div className="alerta alerta--estoque">{painel.erro}</div>}

      {d && (
        <div className="kpis">
          <KpiCard rotulo="Frotas ativas" valor={numero(d.frotasAtivas)} icone={Truck} rodape={`${numero(d.emUso)} em uso agora`} />
          <KpiCard rotulo="Ordens de serviço abertas" valor={numero(d.osAbertas)} icone={Wrench} cor="var(--chart-2)"
            rodape={`Manutenção no período: ${moeda(d.custoManutencao)}`} />
          <KpiCard rotulo="Revisões a vencer" valor={numero(d.revisoesAVencer)} icone={CalendarClock} cor="var(--warn)"
            rodape="Até 30 dias ou 10% do intervalo" />
          <KpiCard rotulo="Revisões vencidas" valor={numero(d.revisoesVencidas)} icone={BadgeCheck} cor="var(--danger)"
            rodape="Por data ou por km/horímetro" />
          <KpiCard rotulo="Km rodados" valor={medida(d.kmRodados, 'km')} icone={Gauge} cor="var(--chart-5)"
            rodape={`Máquinas: ${medida(d.horasTrabalhadas, 'h')} trabalhadas`} />
          <KpiCard rotulo="Custo de combustível" valor={moeda(d.custoCombustivel)} icone={Fuel} cor="var(--chart-3)"
            rodape="Abastecimentos do diário de bordo" />
        </div>
      )}

      {d && (
        <div className="grade-2">
          <Card titulo="Custos mensais da frota" subtitulo="Combustível (diário de bordo) e manutenção (OS)">
            <LinhasMensaisChart dados={d.porMes} series={[
              { chave: 'combustivel', nome: 'Combustível', cor: 'var(--chart-1)' },
              { chave: 'manutencao', nome: 'Manutenção (OS)', cor: 'var(--chart-4)', tracejado: true },
            ]} />
          </Card>
          <Card titulo="Diários de bordo"
            subtitulo={`Referência: ${mesExtenso(d.diariosMesReferencia)} · diário físico entregue em ${mesExtenso(mesSeguinte(d.diariosMesReferencia)).split('/')[0]}`}>
            {d.diariosEntregues + d.diariosNaoEntregues + d.diariosSemRegistro === 0
              ? <div className="vazio">Nenhuma frota para {mesExtenso(d.diariosMesReferencia)}.</div>
              : <DonutChart campo="quantidade" rotuloTotal="Frotas" cores={DIARIO_CORES} dados={[
                  { id: null, nome: 'Entregues', quantidade: d.diariosEntregues, valor: null },
                  { id: null, nome: 'Não entregues', quantidade: d.diariosNaoEntregues, valor: null },
                  { id: null, nome: 'Sem registro', quantidade: d.diariosSemRegistro, valor: null },
                ]} />}
          </Card>
        </div>
      )}

      {d && (
        <div className="grade-2">
          <Card titulo="Quantidade rodada por frota" subtitulo="Km (veículos) e horas (máquinas) no período">
            <RankingChart campo="quantidade" dados={d.trabalhados.slice(0, 12).map((t) => ({
              id: t.veiculoId, nome: `F-${t.frotaNumero} · ${t.equipamento} (${t.unidade})`, quantidade: Math.round(t.rodado), valor: null,
            }))} />
          </Card>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
            <Card titulo="Revisões · visão geral" subtitulo="Frotas ativas">
              <DonutChart campo="quantidade" altura={200}
                cores={['var(--chart-1)', 'var(--warn)', 'var(--danger)', 'var(--muted)']}
                dados={d.revisoes.map((r) => ({ ...r, nome: REVISAO_LABEL[r.nome as StatusRevisao] }))} />
            </Card>
            <Card titulo="Ordens de serviço por status">
              <DonutChart campo="quantidade" altura={200}
                cores={['var(--warn)', 'var(--info)', 'var(--chart-1)', 'var(--muted)']}
                dados={d.osPorStatus.map((r) => ({ ...r, nome: STATUS_OS_LABEL[r.nome as StatusOS] }))} />
            </Card>
          </div>
        </div>
      )}

      {d && (
        <Card titulo="Km / horas trabalhados por equipamento" subtitulo="Consumo médio = km (ou h) por litro" semPadding>
          <DataTable<Trabalhado & { id: number }> porPagina={null} rotuloContador={['equipamento', 'equipamentos']}
            dados={d.trabalhados.map((t) => ({ ...t, id: t.veiculoId }))}
            colunas={[
              { chave: 'frotaNumero', titulo: 'Frota nº', valor: (t) => Number(t.frotaNumero) },
              { chave: 'equipamento', titulo: 'Equipamento', render: (t) => <strong>{t.equipamento}</strong> },
              { chave: 'rodado', titulo: 'Km / h trabalhados', numerica: true, render: (t) => medida(t.rodado, t.unidade) },
              { chave: 'dias', titulo: 'Dias com lançamento', numerica: true },
              { chave: 'litros', titulo: 'Litros', numerica: true, render: (t) => numero(Math.round(t.litros)) },
              { chave: 'combustivel', titulo: 'Combustível', numerica: true, render: (t) => moeda(t.combustivel) },
              { chave: 'consumoMedio', titulo: 'Consumo médio', numerica: true,
                render: (t) => (t.consumoMedio == null ? '—' : `${t.consumoMedio.toFixed(2)} ${t.unidade}/L`) },
            ]} />
        </Card>
      )}

      <Card titulo="Controle de entrega dos diários de bordo" semPadding
        subtitulo={podeFrota ? 'Clique em uma célula para marcar entregue ou não entregue' : 'Frotas ativas'}>
        <div className="tabela-wrap">
          <table className="grade-diarios">
            <thead>
              <tr>
                <th>Frota</th>
                {meses.map((m) => (
                  <th key={m} className={m === d?.diariosMesReferencia ? 'mes-referencia' : undefined}
                    title={m === d?.diariosMesReferencia ? 'Mês de referência do card "Diários de bordo"' : undefined}>{mesCurto(m)}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {(ativos.dados ?? []).map((v) => (
                <tr key={v.id}>
                  <td><strong>F-{v.frotaNumero}</strong> <span style={{ color: 'var(--muted)' }}>{v.equipamento}</span></td>
                  {meses.map((m) => {
                    const st = v.diarios[m];
                    return (
                      <td key={m} className={m === d?.diariosMesReferencia ? 'mes-referencia' : undefined}>
                        <button disabled={!podeFrota} onClick={() => alternarDiario(v.id, m, st)}
                          className={`celula-diario ${st === undefined ? 'vazio' : st ? 'sim' : 'nao'}`}>
                          {st === undefined ? '—' : st ? 'Entregue' : 'Não entregue'}
                        </button>
                      </td>
                    );
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Card>
    </>
  );
}
