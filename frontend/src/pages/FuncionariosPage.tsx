import { useMemo, useState } from 'react';
import { ClipboardList, DollarSign, Download, Plus, ScanFace, Upload, UserCheck, UserX, Users } from 'lucide-react';
import { dashboardApi, funcionarioApi, planilhaApi } from '@/api/services';
import { MODO_DEMO, mensagemErro } from '@/api/http';
import ModalImportacaoPlanilha from '@/components/ui/ModalImportacaoPlanilha';
import { useCarregar } from '@/hooks/useCarregar';
import { useAuth } from '@/context/AuthContext';
import { useToast } from '@/components/ui/Toast';
import KpiCard from '@/components/ui/KpiCard';
import Card from '@/components/ui/Card';
import DataTable, { type Coluna } from '@/components/ui/DataTable';
import { Campo, ConfirmDialog, FormModal, Modal } from '@/components/ui/Modal';
import { AtivoBadge, TipoBadge } from '@/components/ui/Badges';
import PeriodoFiltro, { periodoPadrao } from '@/components/ui/PeriodoFiltro';
import { DonutChart, RankingChart } from '@/components/charts/Charts';
import BiometriaModal from '@/components/biometria/BiometriaModal';
import { EQUIPES, type Funcionario, type FuncionarioForm, type Movimentacao } from '@/types';
import { data, moeda, numero } from '@/utils/format';
import { exportarXlsx } from '@/utils/xlsx';

const VAZIO: FuncionarioForm = {
  matricula: '', nome: '', cpf: '', cargo: '', setor: 'Operação', dataAdmissao: '', ativo: true, observacoes: '',
};

export default function FuncionariosPage() {
  const { podeEditar } = useAuth();
  const avisar = useToast();
  const [periodo, setPeriodo] = useState(periodoPadrao);
  const [busca, setBusca] = useState('');
  const [cargo, setCargo] = useState('');
  const [situacao, setSituacao] = useState<'' | 'true' | 'false'>('true');

  const lista = useCarregar(() => funcionarioApi.listar({ busca, cargo, ativo: situacao }), [busca, cargo, situacao]);
  const dash = useCarregar(() => dashboardApi.funcionarios({ ...periodo, cargo }), [periodo, cargo]);
  const todos = useCarregar(() => funcionarioApi.listar(), []);
  const cargos = useMemo(() => [...new Set((todos.dados ?? []).map((f) => f.cargo))].sort(), [todos.dados]);

  const [form, setForm] = useState<FuncionarioForm>(VAZIO);
  const [editando, setEditando] = useState<Funcionario | null>(null);
  const [modal, setModal] = useState(false);
  const [salvando, setSalvando] = useState(false);
  const [excluir, setExcluir] = useState<Funcionario | null>(null);
  const [ficha, setFicha] = useState<{ f: Funcionario; itens: Movimentacao[] } | null>(null);
  const [biometria, setBiometria] = useState<Funcionario | null>(null);
  const [importar, setImportar] = useState(false);
  const [exportando, setExportando] = useState(false);

  const exportarLocal = () => exportarXlsx('funcionarios', (lista.dados ?? []).map((f) => ({
    'Matrícula': f.matricula, 'Nome': f.nome, 'Cargo': f.cargo, 'Setor': f.setor, 'Admissão': f.dataAdmissao,
    'Itens recebidos': f.itensRecebidos, 'Custo total': f.custoTotal, 'Última retirada': f.ultimaRetirada,
    'Biometria facial': f.biometriaCadastrada ? 'Cadastrada' : 'Pendente', 'Situação': f.ativo ? 'Ativo' : 'Inativo',
  })), { aba: 'Funcionários' });
  // relatório do servidor com os filtros ativos (busca, cargo e situação)
  async function exportarPlanilha() {
    setExportando(true);
    try {
      if (MODO_DEMO) exportarLocal();
      else await planilhaApi.exportarColaboradores({ busca, cargo, ativo: situacao === '' ? '' : situacao === 'true' });
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setExportando(false);
    }
  }
  const set = <K extends keyof FuncionarioForm>(k: K, v: FuncionarioForm[K]) => setForm((x) => ({ ...x, [k]: v }));

  const abrir = (f?: Funcionario) => {
    setEditando(f ?? null);
    setForm(f ? { ...f, cpf: f.cpf ?? '', setor: f.setor ?? '', dataAdmissao: f.dataAdmissao ?? '', observacoes: f.observacoes ?? '' } : VAZIO);
    setModal(true);
  };

  const recarregarTudo = () => { lista.recarregar(); dash.recarregar(); todos.recarregar(); };

  async function salvar() {
    setSalvando(true);
    try {
      const payload = { ...form, dataAdmissao: form.dataAdmissao || null };
      if (editando) await funcionarioApi.atualizar(editando.id, payload);
      else await funcionarioApi.criar(payload);
      avisar(editando ? 'Funcionário atualizado.' : 'Funcionário cadastrado.');
      setModal(false);
      recarregarTudo();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setSalvando(false);
    }
  }

  async function confirmarExclusao() {
    if (!excluir) return;
    try {
      await funcionarioApi.excluir(excluir.id);
      avisar(excluir.itensRecebidos > 0 ? 'Funcionário inativado (possui ficha de EPI).' : 'Funcionário excluído.');
      recarregarTudo();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setExcluir(null);
    }
  }

  async function abrirFicha(f: Funcionario) {
    try {
      setFicha({ f, itens: await funcionarioApi.ficha(f.id) });
    } catch (e) {
      avisar(mensagemErro(e), true);
    }
  }

  const colunas: Coluna<Funcionario>[] = [
    { chave: 'matricula', titulo: 'Matrícula', valor: (f) => Number(f.matricula) },
    { chave: 'nome', titulo: 'Nome', render: (f) => <strong>{f.nome}</strong> },
    { chave: 'cargo', titulo: 'Cargo' },
    { chave: 'dataAdmissao', titulo: 'Admissão', render: (f) => data(f.dataAdmissao) },
    { chave: 'itensRecebidos', titulo: 'Itens recebidos', numerica: true },
    { chave: 'custoTotal', titulo: 'Custo total', numerica: true, render: (f) => moeda(f.custoTotal) },
    { chave: 'ultimaRetirada', titulo: 'Última retirada', render: (f) => data(f.ultimaRetirada) },
    { chave: 'biometriaCadastrada', titulo: 'Biometria', valor: (f) => (f.biometriaCadastrada ? 1 : 0), render: (f) => (f.biometriaCadastrada
      ? <span className="badge badge--ok" title={`Atualizada em ${f.biometriaAtualizadaEm ? new Date(f.biometriaAtualizadaEm).toLocaleString('pt-BR') : '—'}`}>Cadastrada</span>
      : <span className="badge badge--neutro">Pendente</span>) },
    { chave: 'ativo', titulo: 'Situação', valor: (f) => (f.ativo ? 1 : 0), render: (f) => <AtivoBadge ativo={f.ativo} /> },
  ];

  const d = dash.dados;
  return (
    <>
      <div className="cabecalho-pagina">
        <div>
          <h2 style={{ margin: 0 }}>Funcionários</h2>
          <p>Cadastro de colaboradores, ficha individual de EPI e custo por pessoa.</p>
        </div>
        {podeEditar && (
          <div className="acoes-cabecalho">
            <button className="btn" onClick={() => setImportar(true)}><Upload size={16} /> Importar colaboradores</button>
            <button className="btn" onClick={exportarPlanilha} disabled={exportando}>
              <Download size={16} /> {exportando ? 'Gerando…' : 'Exportar planilha'}
            </button>
            <button className="btn btn--primario" onClick={() => abrir()}><Plus size={16} /> Novo funcionário</button>
          </div>
        )}
      </div>

      <div className="card filtros">
        <PeriodoFiltro valor={periodo} onChange={setPeriodo} />
        <Campo label="Cargo">
          <select value={cargo} onChange={(e) => setCargo(e.target.value)}>
            <option value="">Todos</option>
            {cargos.map((c) => <option key={c}>{c}</option>)}
          </select>
        </Campo>
      </div>

      {d && (
        <div className="kpis">
          <KpiCard rotulo="Funcionários ativos" valor={numero(d.ativos)} icone={UserCheck} />
          <KpiCard rotulo="Inativos" valor={numero(d.inativos)} icone={UserX} cor="var(--muted)" />
          <KpiCard rotulo="Atendidos no período" valor={numero(d.atendidosPeriodo)} icone={Users} cor="var(--chart-2)" />
          <KpiCard rotulo="Custo médio por funcionário" valor={moeda(d.custoMedioPorFuncionario)} icone={DollarSign} cor="var(--warn)" />
        </div>
      )}

      {d && (
        <div className="grade-2">
          <Card titulo="Custo de EPIs por funcionário" subtitulo="Top 10 no período">
            <RankingChart dados={d.rankingCusto} />
          </Card>
          <Card titulo="Custo por cargo">
            <DonutChart dados={d.custoPorCargo} />
          </Card>
        </div>
      )}

      <Card semPadding>
        <div className="filtros">
          <Campo label="Buscar">
            <input placeholder="Nome ou matrícula" value={busca} onChange={(e) => setBusca(e.target.value)} />
          </Campo>
          <Campo label="Situação">
            <select value={situacao} onChange={(e) => setSituacao(e.target.value as typeof situacao)}>
              <option value="true">Ativos</option>
              <option value="false">Inativos</option>
              <option value="">Todos</option>
            </select>
          </Campo>
          {!podeEditar && (
            <button className="btn" style={{ marginLeft: 'auto' }} onClick={exportarLocal}>
              <Download size={16} /> Exportar Excel
            </button>
          )}
        </div>
        <DataTable colunas={colunas} dados={lista.dados ?? []} porPagina={null} rotuloContador={['colaborador', 'colaboradores']}
          acoesExtras={(f) => (
            <>
              {podeEditar && f.ativo && (
                <button className="btn" title="Biometria facial" aria-label="Biometria facial" onClick={() => setBiometria(f)}>
                  <ScanFace size={15} />
                </button>
              )}
              <button className="btn" title="Ficha de EPI" aria-label="Ficha de EPI" onClick={() => abrirFicha(f)}><ClipboardList size={15} /></button>
            </>
          )}
          onEditar={podeEditar ? abrir : undefined}
          onExcluir={podeEditar ? setExcluir : undefined} />
      </Card>

      <FormModal titulo={editando ? `Editar · ${editando.nome}` : 'Novo funcionário'} aberto={modal}
        salvando={salvando} onFechar={() => setModal(false)} onSalvar={salvar}>
        <Campo label="Matrícula *"><input required value={form.matricula} onChange={(e) => set('matricula', e.target.value)} /></Campo>
        <Campo label="CPF"><input placeholder="000.000.000-00" value={form.cpf ?? ''} onChange={(e) => set('cpf', e.target.value)} /></Campo>
        <Campo label="Nome completo *" inteiro><input required value={form.nome} onChange={(e) => set('nome', e.target.value)} /></Campo>
        <Campo label="Cargo *">
          <input required list="cargos" value={form.cargo} onChange={(e) => set('cargo', e.target.value)} />
          <datalist id="cargos">{cargos.map((c) => <option key={c} value={c} />)}</datalist>
        </Campo>
        <Campo label="Setor / equipe">
          <input list="equipes-encarregados" value={form.setor ?? ''} onChange={(e) => set('setor', e.target.value)} />
          {/* o setor igual ao da equipe coloca o colaborador sob o encarregado dela */}
          <datalist id="equipes-encarregados">{EQUIPES.map((e) => <option key={e} value={e} />)}</datalist>
        </Campo>
        <Campo label="Data de admissão"><input type="date" value={form.dataAdmissao ?? ''} onChange={(e) => set('dataAdmissao', e.target.value)} /></Campo>
        <Campo label="Situação">
          <select value={String(form.ativo)} onChange={(e) => set('ativo', e.target.value === 'true')}>
            <option value="true">Ativo</option>
            <option value="false">Inativo</option>
          </select>
        </Campo>
        <Campo label="Observações" inteiro><textarea rows={2} value={form.observacoes ?? ''} onChange={(e) => set('observacoes', e.target.value)} /></Campo>
      </FormModal>

      <BiometriaModal funcionario={biometria} onFechar={() => setBiometria(null)} onAtualizado={recarregarTudo} />

      {podeEditar && (
        <ModalImportacaoPlanilha modulo="colaboradores" aberto={importar} onFechar={() => setImportar(false)}
          onImportado={() => { lista.recarregar(); dash.recarregar(); }} />
      )}

      <ConfirmDialog aberto={!!excluir} onCancelar={() => setExcluir(null)} onConfirmar={confirmarExclusao}
        mensagem={excluir && (excluir.itensRecebidos > 0
          ? <><strong>{excluir.nome}</strong> possui ficha de EPI. Ele será <strong>inativado</strong> para preservar o histórico (NR-6).</>
          : <>Excluir <strong>{excluir.nome}</strong> definitivamente?</>)} />

      <Modal largo titulo={`Ficha individual de EPI · ${ficha?.f.nome ?? ''}`} aberto={!!ficha} onFechar={() => setFicha(null)}
        rodape={<button className="btn" onClick={() => window.print()}>Imprimir</button>}>
        {ficha && (
          <>
            <p style={{ marginTop: 0, color: 'var(--muted)' }}>
              Matrícula {ficha.f.matricula} · {ficha.f.cargo} · Admissão {data(ficha.f.dataAdmissao)}
            </p>
            <DataTable porPagina={null} rotuloContador={['registro', 'registros']} dados={ficha.itens} vazio="Nenhum EPI registrado para este funcionário."
              colunas={[
                { chave: 'data', titulo: 'Data', render: (m) => data(m.data) },
                { chave: 'epiDescricao', titulo: 'EPI' },
                { chave: 'epiCa', titulo: 'CA', render: (m) => m.epiCa ?? '—' },
                { chave: 'quantidade', titulo: 'Qtd', numerica: true },
                { chave: 'tipo', titulo: 'Movimento', render: (m) => <TipoBadge tipo={m.tipo} /> },
                { chave: 'valorTotal', titulo: 'Valor', numerica: true, render: (m) => moeda(m.valorTotal) },
                { chave: 'observacoes', titulo: 'Observações', render: (m) => m.observacoes ?? '—' },
              ]} />
          </>
        )}
      </Modal>
    </>
  );
}
