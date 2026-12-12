import { useMemo, useState } from 'react';
import { BadgeCheck, CalendarClock, Cog, Download, Plus, Tractor, Truck, Upload, Wrench } from 'lucide-react';
import { veiculoApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { useCarregar } from '@/hooks/useCarregar';
import { useAuth } from '@/context/AuthContext';
import { useToast } from '@/components/ui/Toast';
import KpiCard from '@/components/ui/KpiCard';
import ModalImportacaoPlanilha from '@/components/ui/ModalImportacaoPlanilha';
import Card from '@/components/ui/Card';
import DataTable, { type Coluna } from '@/components/ui/DataTable';
import { Campo, ConfirmDialog, FormModal } from '@/components/ui/Modal';
import { AtivoBadge, RevisaoBadge } from '@/components/ui/Badges';
import { DonutChart, RankingChart } from '@/components/charts/Charts';
import {
  REVISAO_LABEL, TIPO_VEICULO_LABEL, type StatusRevisao, type TipoVeiculo, type Veiculo, type VeiculoForm,
} from '@/types/frota';
import { data, hojeISO, medida, numero, semVazios } from '@/utils/format';
import { exportarXlsx } from '@/utils/xlsx';

const VAZIO: VeiculoForm = {
  frotaNumero: '', tipo: 'VEICULO', equipamento: '', marca: '', modelo: '', anoFabricacao: '', placa: '', ativo: true,
  medidorAtual: '', dataUltimaRevisao: '', medidorUltimaRevisao: '', intervaloRevisao: 10000, validadeRevisaoMeses: 6,
  observacoes: '',
};

export default function VeiculosPage() {
  const { podeFrota, podeEditar } = useAuth();
  const [importar, setImportar] = useState(false);
  const avisar = useToast();
  const [busca, setBusca] = useState('');
  const [tipo, setTipo] = useState<TipoVeiculo | ''>('');
  const [situacao, setSituacao] = useState<'' | 'true' | 'false'>('true');
  const [revisao, setRevisao] = useState<StatusRevisao | ''>('');
  const lista = useCarregar(() => veiculoApi.listar({ busca, tipo, ativo: situacao, revisao }), [busca, tipo, situacao, revisao]);
  const todos = useCarregar(() => veiculoApi.listar(), []);

  const [form, setForm] = useState<VeiculoForm>(VAZIO);
  const [editando, setEditando] = useState<Veiculo | null>(null);
  const [modal, setModal] = useState(false);
  const [salvando, setSalvando] = useState(false);
  const [excluir, setExcluir] = useState<Veiculo | null>(null);
  const [rev, setRev] = useState<{ v: Veiculo; data: string; medidor: number | '' } | null>(null);
  const set = <K extends keyof VeiculoForm>(k: K, v: VeiculoForm[K]) => setForm((f) => ({ ...f, [k]: v }));

  const abrir = (v?: Veiculo) => {
    setEditando(v ?? null);
    setForm(v ? {
      frotaNumero: v.frotaNumero, tipo: v.tipo, equipamento: v.equipamento, marca: v.marca ?? '', modelo: v.modelo ?? '',
      anoFabricacao: v.anoFabricacao ?? '', placa: v.placa ?? '', ativo: v.ativo, medidorAtual: v.medidorAtual ?? '',
      dataUltimaRevisao: v.dataUltimaRevisao ?? '', medidorUltimaRevisao: v.medidorUltimaRevisao ?? '',
      intervaloRevisao: v.intervaloRevisao, validadeRevisaoMeses: v.validadeRevisaoMeses, observacoes: v.observacoes ?? '',
    } : VAZIO);
    setModal(true);
  };
  const recarregar = () => { lista.recarregar(); todos.recarregar(); };

  async function salvar() {
    setSalvando(true);
    try {
      if (editando) await veiculoApi.atualizar(editando.id, semVazios(form) as never);
      else await veiculoApi.criar(semVazios(form) as never);
      avisar(editando ? 'Veículo atualizado.' : 'Veículo cadastrado.');
      setModal(false);
      recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setSalvando(false);
    }
  }

  async function confirmarExclusao() {
    if (!excluir) return;
    try {
      const r = await veiculoApi.excluir(excluir.id);
      avisar(r.excluido ? 'Veículo excluído.' : 'Veículo inativado (possui diários ou OS).');
      recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setExcluir(null);
    }
  }

  async function salvarRevisao() {
    if (!rev || rev.medidor === '') return;
    try {
      await veiculoApi.registrarRevisao(rev.v.id, rev.data, Number(rev.medidor));
      avisar(`Revisão da frota ${rev.v.frotaNumero} registrada.`);
      setRev(null);
      recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    }
  }

  // ---------------- indicadores (sobre todos os cadastros)
  const t = todos.dados ?? [];
  const ativos = t.filter((v) => v.ativo);
  const porEquip = useMemo(() => {
    const g = new Map<string, number>();
    ativos.forEach((v) => g.set(v.equipamento, (g.get(v.equipamento) ?? 0) + 1));
    return [...g.entries()].map(([nome, q]) => ({ id: null, nome, quantidade: q, valor: null }))
      .sort((a, b) => b.quantidade - a.quantidade);
  }, [ativos]);
  const revisoes = (['EM_DIA', 'EM_ATENCAO', 'VENCIDO', 'SEM_REGISTRO'] as StatusRevisao[])
    .map((s) => ({ id: null, nome: REVISAO_LABEL[s], quantidade: ativos.filter((v) => v.statusRevisao === s).length, valor: null }));

  const colunas: Coluna<Veiculo>[] = [
    { chave: 'frotaNumero', titulo: 'Frota nº', valor: (v) => Number(v.frotaNumero), render: (v) => <strong>F-{v.frotaNumero}</strong> },
    { chave: 'equipamento', titulo: 'Equipamento', render: (v) => <strong>{v.equipamento}</strong> },
    { chave: 'tipo', titulo: 'Tipo', valor: (v) => TIPO_VEICULO_LABEL[v.tipo], render: (v) => TIPO_VEICULO_LABEL[v.tipo] },
    { chave: 'marca', titulo: 'Marca / modelo', valor: (v) => v.marca, render: (v) => [v.marca, v.modelo].filter(Boolean).join(' · ') || '—' },
    { chave: 'anoFabricacao', titulo: 'Ano', numerica: true, render: (v) => v.anoFabricacao ?? '—' },
    { chave: 'placa', titulo: 'Placa', render: (v) => v.placa ?? '—' },
    { chave: 'medidorAtual', titulo: 'Km / h atual', numerica: true, render: (v) => medida(v.medidorAtual, v.unidade) },
    { chave: 'medidorProximaRevisao', titulo: 'Próx. revisão', numerica: true, render: (v) => medida(v.medidorProximaRevisao, v.unidade) },
    { chave: 'validadeRevisao', titulo: 'Validade revisão', render: (v) => v.validadeRevisao ? (
      <span style={{ color: (v.diasParaVencer ?? 0) < 0 ? 'var(--danger)' : undefined }}>
        {data(v.validadeRevisao)} <span style={{ color: 'var(--muted)' }}>({v.diasParaVencer} d)</span>
      </span>) : '—' },
    { chave: 'statusRevisao', titulo: 'Revisão', render: (v) => <RevisaoBadge status={v.statusRevisao} /> },
    { chave: 'ativo', titulo: 'Situação', valor: (v) => (v.ativo ? 1 : 0), render: (v) => <AtivoBadge ativo={v.ativo} /> },
  ];

  return (
    <>
      <div className="cabecalho-pagina">
        <div>
          <h2 style={{ margin: 0 }}>Veículos e Máquinas</h2>
          <p>Cadastro da frota, hodômetro/horímetro e revisões preventivas.</p>
        </div>
        {(podeFrota || podeEditar) && (
          <div className="acoes-cabecalho">
            {/* planilhas: só o almoxarifado (ADMIN/ALMOXARIFE), como no backend */}
            {podeEditar && <button className="btn" onClick={() => setImportar(true)}><Upload size={16} /> Importar planilha</button>}
            {podeFrota && <button className="btn btn--primario" onClick={() => abrir()}><Plus size={16} /> Novo veículo/máquina</button>}
          </div>
        )}
      </div>

      <div className="kpis">
        <KpiCard rotulo="Frotas ativas" valor={numero(ativos.length)} icone={Truck} rodape={`${numero(t.length)} cadastradas no total`} />
        <KpiCard rotulo="Veículos ativos" valor={numero(ativos.filter((v) => v.tipo === 'VEICULO').length)} icone={Truck} cor="var(--chart-2)" />
        <KpiCard rotulo="Máquinas ativas" valor={numero(ativos.filter((v) => v.tipo === 'MAQUINA').length)} icone={Tractor} cor="var(--chart-5)" />
        <KpiCard rotulo="Revisões vencidas" valor={numero(revisoes[2].quantidade)} icone={BadgeCheck} cor="var(--danger)" />
        <KpiCard rotulo="Revisões em atenção" valor={numero(revisoes[1].quantidade)} icone={CalendarClock} cor="var(--warn)" />
        <KpiCard rotulo="Sem registro de revisão" valor={numero(revisoes[3].quantidade)} icone={Cog} cor="var(--muted)" />
      </div>

      <div className="grade-2">
        <Card titulo="Frotas ativas por tipo de equipamento">
          <RankingChart campo="quantidade" dados={porEquip} />
        </Card>
        <Card titulo="Situação das revisões" subtitulo="Frotas ativas">
          <DonutChart campo="quantidade" dados={revisoes}
            cores={['var(--chart-1)', 'var(--warn)', 'var(--danger)', 'var(--muted)']} />
        </Card>
      </div>

      <Card semPadding>
        <div className="filtros">
          <Campo label="Buscar">
            <input placeholder="Frota, equipamento, placa, marca" value={busca} onChange={(e) => setBusca(e.target.value)} />
          </Campo>
          <Campo label="Tipo">
            <select value={tipo} onChange={(e) => setTipo(e.target.value as TipoVeiculo | '')}>
              <option value="">Todos</option><option value="VEICULO">Veículos</option><option value="MAQUINA">Máquinas</option>
            </select>
          </Campo>
          <Campo label="Situação">
            <select value={situacao} onChange={(e) => setSituacao(e.target.value as typeof situacao)}>
              <option value="true">Ativos</option><option value="false">Inativos</option><option value="">Todos</option>
            </select>
          </Campo>
          <Campo label="Revisão">
            <select value={revisao} onChange={(e) => setRevisao(e.target.value as StatusRevisao | '')}>
              <option value="">Todas</option>
              {Object.entries(REVISAO_LABEL).map(([k, l]) => <option key={k} value={k}>{l}</option>)}
            </select>
          </Campo>
          <button className="btn" style={{ marginLeft: 'auto' }} onClick={() => exportarXlsx('veiculos', (lista.dados ?? []).map((v) => ({
            'Frota': v.frotaNumero, 'Tipo': TIPO_VEICULO_LABEL[v.tipo], 'Equipamento': v.equipamento, 'Marca': v.marca,
            'Modelo': v.modelo, 'Ano': v.anoFabricacao, 'Placa': v.placa, 'Medidor atual': v.medidorAtual, 'Unidade': v.unidade,
            'Última revisão': v.dataUltimaRevisao, 'Próxima revisão (medidor)': v.medidorProximaRevisao,
            'Validade da revisão': v.validadeRevisao, 'Situação da revisão': REVISAO_LABEL[v.statusRevisao],
            'Situação': v.ativo ? 'Ativo' : 'Inativo',
          })), { aba: 'Veículos e máquinas' })}>
            <Download size={16} /> Exportar Excel
          </button>
        </div>
        <DataTable colunas={colunas} dados={lista.dados ?? []} porPagina={null} rotuloContador={['veículo', 'veículos']}
          acoesExtras={podeFrota ? (v) => (
            <button className="btn" title="Registrar revisão" onClick={() => setRev({ v, data: hojeISO(), medidor: v.medidorAtual ?? '' })}>
              <Wrench size={15} />
            </button>) : undefined}
          onEditar={podeFrota ? abrir : undefined}
          onExcluir={podeFrota ? setExcluir : undefined} />
      </Card>

      <FormModal titulo={editando ? `Editar frota ${editando.frotaNumero}` : 'Novo veículo / máquina'} aberto={modal}
        salvando={salvando} onFechar={() => setModal(false)} onSalvar={salvar}>
        <Campo label="Frota nº *"><input required value={form.frotaNumero} onChange={(e) => set('frotaNumero', e.target.value)} /></Campo>
        <Campo label="Tipo *">
          <select value={form.tipo} onChange={(e) => {
            const tp = e.target.value as TipoVeiculo;
            setForm((f) => ({ ...f, tipo: tp, intervaloRevisao: tp === 'VEICULO' ? 10000 : 250 }));
          }}>
            <option value="VEICULO">Veículo (km)</option><option value="MAQUINA">Máquina (horas)</option>
          </select>
        </Campo>
        <Campo label="Equipamento *" inteiro>
          <input required placeholder="Ex.: Caminhão Caçamba, Escavadeira Hidráulica" value={form.equipamento} onChange={(e) => set('equipamento', e.target.value)} />
        </Campo>
        <Campo label="Marca"><input value={form.marca} onChange={(e) => set('marca', e.target.value)} /></Campo>
        <Campo label="Modelo"><input value={form.modelo} onChange={(e) => set('modelo', e.target.value)} /></Campo>
        <Campo label="Ano de fabricação"><input type="number" min={1950} max={2100} value={form.anoFabricacao} onChange={(e) => set('anoFabricacao', e.target.value === '' ? '' : Number(e.target.value))} /></Campo>
        <Campo label={form.tipo === 'VEICULO' ? 'Placa *' : 'Placa'}>
          <input required={form.tipo === 'VEICULO' && form.ativo} placeholder="ABC1D23" value={form.placa} onChange={(e) => set('placa', e.target.value.toUpperCase())} />
        </Campo>
        <Campo label={form.tipo === 'VEICULO' ? 'Hodômetro atual (km)' : 'Horímetro atual (h)'}>
          <input type="number" min={0} step="0.1" value={form.medidorAtual} onChange={(e) => set('medidorAtual', e.target.value === '' ? '' : Number(e.target.value))} />
        </Campo>
        <Campo label="Situação">
          <select value={String(form.ativo)} onChange={(e) => set('ativo', e.target.value === 'true')}>
            <option value="true">Ativo</option><option value="false">Inativo</option>
          </select>
        </Campo>
        <Campo label="Data da última revisão"><input type="date" max={hojeISO()} value={form.dataUltimaRevisao} onChange={(e) => set('dataUltimaRevisao', e.target.value)} /></Campo>
        <Campo label={`Km/h na última revisão`}>
          <input type="number" min={0} step="0.1" value={form.medidorUltimaRevisao} onChange={(e) => set('medidorUltimaRevisao', e.target.value === '' ? '' : Number(e.target.value))} />
        </Campo>
        <Campo label={`Intervalo de revisão (${form.tipo === 'VEICULO' ? 'km' : 'h'})`}>
          <input type="number" min={1} value={form.intervaloRevisao} onChange={(e) => set('intervaloRevisao', e.target.value === '' ? '' : Number(e.target.value))} />
        </Campo>
        <Campo label="Validade da revisão (meses)">
          <input type="number" min={1} value={form.validadeRevisaoMeses} onChange={(e) => set('validadeRevisaoMeses', e.target.value === '' ? '' : Number(e.target.value))} />
        </Campo>
        <Campo label="Observações" inteiro><textarea rows={2} value={form.observacoes} onChange={(e) => set('observacoes', e.target.value)} /></Campo>
      </FormModal>

      <FormModal titulo={`Registrar revisão · frota ${rev?.v.frotaNumero ?? ''}`} aberto={!!rev}
        onFechar={() => setRev(null)} onSalvar={salvarRevisao}>
        <Campo label="Data da revisão *">
          <input type="date" required max={hojeISO()} value={rev?.data ?? ''} onChange={(e) => rev && setRev({ ...rev, data: e.target.value })} />
        </Campo>
        <Campo label={`${rev?.v.tipo === 'MAQUINA' ? 'Horímetro' : 'Hodômetro'} na revisão *`}>
          <input type="number" required min={0} step="0.1" value={rev?.medidor ?? ''}
            onChange={(e) => rev && setRev({ ...rev, medidor: e.target.value === '' ? '' : Number(e.target.value) })} />
        </Campo>
        {rev && (
          <div className="alerta alerta--ca inteiro">
            Próxima revisão: {medida((Number(rev.medidor) || 0) + rev.v.intervaloRevisao, rev.v.unidade)} ou em {rev.v.validadeRevisaoMeses} meses, o que vier primeiro.
          </div>
        )}
      </FormModal>

      <ConfirmDialog aberto={!!excluir} onCancelar={() => setExcluir(null)} onConfirmar={confirmarExclusao}
        mensagem={<>Excluir a frota <strong>{excluir?.frotaNumero} · {excluir?.equipamento}</strong>? Se houver diários de bordo ou OS, ela será apenas <strong>inativada</strong>.</>} />
      {podeEditar && (
        <ModalImportacaoPlanilha modulo="veiculos" aberto={importar} onFechar={() => setImportar(false)}
          onImportado={recarregar} />
      )}
    </>
  );
}
