import { useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { DollarSign, Download, FileText, Hash, Package, Plus, Printer, Receipt, Upload } from 'lucide-react';
import { dashboardApi, epiApi, funcionarioApi, movimentacaoApi, planilhaApi, requisicaoApi } from '@/api/services';
import { MODO_DEMO, mensagemErro } from '@/api/http';
import ModalImportacaoPlanilha from '@/components/ui/ModalImportacaoPlanilha';
import { Modal } from '@/components/ui/Modal';
import { useCarregar } from '@/hooks/useCarregar';
import { useAuth } from '@/context/AuthContext';
import { useToast } from '@/components/ui/Toast';
import KpiCard from '@/components/ui/KpiCard';
import Card from '@/components/ui/Card';
import DataTable, { type Coluna } from '@/components/ui/DataTable';
import { Campo, ConfirmDialog, FormModal } from '@/components/ui/Modal';
import { TipoBadge } from '@/components/ui/Badges';
import PeriodoFiltro, { periodoPadrao } from '@/components/ui/PeriodoFiltro';
import { ColunasMensaisChart, DonutChart, RankingChart, TendenciaChart } from '@/components/charts/Charts';
import { CATEGORIAS, EQUIPES, TIPO_LABEL, type Movimentacao, type MovimentacaoForm, type TipoMovimentacao } from '@/types';
import { data, hojeISO, moeda, numero } from '@/utils/format';
import { exportarXlsx } from '@/utils/xlsx';
import { imprimirComprovante } from '@/components/requisicao/ComprovanteRetirada';

type Modo = 'entradas' | 'saidas';
const TIPOS_SAIDA: TipoMovimentacao[] = ['ENTREGA', 'DEVOLUCAO', 'BAIXA'];
const ABAS: Record<string, string> = { TODAS: 'Todas', ENTREGA: 'Entregas', DEVOLUCAO: 'Devoluções', BAIXA: 'Baixas' };

const paraPlanilha = (m: Movimentacao) => ({
  'Data': m.data, 'Tipo': TIPO_LABEL[m.tipo], 'Código': m.epiCodigo, 'Item': m.epiDescricao, 'CA': m.epiCa,
  'Funcionário': m.funcionarioNome, 'Matrícula': m.funcionarioMatricula, 'Quantidade': m.quantidade,
  'Valor unitário': m.valorUnitario, 'Valor total': m.valorTotal, 'Documento': m.documento, 'Fornecedor': m.fornecedor,
  'OS': m.osNumero ?? null, 'Validação': m.metodoValidacao === 'FACIAL' ? 'Biometria facial' : m.metodoValidacao === 'CONTINGENCIA' ? 'Contingência' : null,
  'Score biométrico': m.scoreBiometrico != null ? Number(m.scoreBiometrico) : null, 'Observações': m.observacoes,
  'Registrado por': m.registradoPor,
});

export default function MovimentacoesPage({ modo }: { modo: Modo }) {
  const entradas = modo === 'entradas';
  const { podeEditar } = useAuth();
  const avisar = useToast();

  const [periodo, setPeriodo] = useState(periodoPadrao);
  const [aba, setAba] = useState<TipoMovimentacao | 'TODAS'>('TODAS');
  const [epiId, setEpiId] = useState('');
  const [funcionarioId, setFuncionarioId] = useState('');
  const [categoria, setCategoria] = useState('');
  const [busca, setBusca] = useState('');

  // ao trocar entre Entradas/Saídas, limpa os filtros específicos
  useEffect(() => { setAba('TODAS'); setFuncionarioId(''); }, [modo]);

  const tipos: TipoMovimentacao[] = entradas ? ['ENTRADA'] : aba === 'TODAS' ? TIPOS_SAIDA : [aba];
  const filtro = {
    ...periodo, tipos, categoria: categoria || undefined, busca: busca || undefined,
    epiId: epiId ? Number(epiId) : undefined, funcionarioId: funcionarioId ? Number(funcionarioId) : undefined,
  };
  const chave = JSON.stringify(filtro);

  const lista = useCarregar(() => movimentacaoApi.listar(filtro), [chave]);
  const dash = useCarregar(() => dashboardApi.movimentacoes({ ...filtro, busca: undefined }), [chave]);
  const epis = useCarregar(() => epiApi.listar(), []);
  const funcs = useCarregar(() => funcionarioApi.listar({ ativo: true }), []);

  // ---------------- formulário
  const vazio = (): MovimentacaoForm => ({
    data: hojeISO(), tipo: entradas ? 'ENTRADA' : 'ENTREGA', epiId: '', funcionarioId: '',
    quantidade: 1, valorUnitario: null, documento: '', fornecedor: '', observacoes: '',
  });
  const [form, setForm] = useState<MovimentacaoForm>(vazio);
  const [editando, setEditando] = useState<Movimentacao | null>(null);
  const [modal, setModal] = useState(false);
  const [salvando, setSalvando] = useState(false);
  const [excluir, setExcluir] = useState<Movimentacao | null>(null);
  const [importar, setImportar] = useState(false);
  const [exportarAberto, setExportarAberto] = useState(false);
  const [exportando, setExportando] = useState(false);

  const exportarLocal = () => exportarXlsx(modo, (lista.dados ?? []).map(paraPlanilha), { aba: entradas ? 'Entradas' : 'Saídas' });
  /** Relatório do servidor: filtros da tela + (saídas) setor/equipe e encarregado solicitante. */
  async function exportarPlanilha(extra: { setor?: string; encarregadoId?: number } = {}) {
    setExportando(true);
    try {
      if (MODO_DEMO) exportarLocal();
      else await planilhaApi.exportarMovimentacoes({ ...filtro, ...extra });
      setExportarAberto(false);
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setExportando(false);
    }
  }
  const set = <K extends keyof MovimentacaoForm>(k: K, v: MovimentacaoForm[K]) => setForm((f) => ({ ...f, [k]: v }));
  const epiSel = useMemo(() => epis.dados?.find((e) => e.id === form.epiId), [epis.dados, form.epiId]);

  // Ação "Repor" dos alertas da Visão Geral: /entradas?novo=1&epi=<id>&qtd=<n> abre a entrada já preenchida
  const [params, setParams] = useSearchParams();
  useEffect(() => {
    if (!entradas || params.get('novo') !== '1' || !epis.dados) return;
    const epi = epis.dados.find((e) => e.id === Number(params.get('epi')));
    if (podeEditar) {
      setEditando(null);
      setForm({ ...vazio(), epiId: epi?.id ?? '', quantidade: Math.max(1, Number(params.get('qtd')) || 1),
        valorUnitario: epi?.valorUnitario ?? null, observacoes: epi ? 'Reposição: item abaixo do estoque mínimo' : '' });
      setModal(true);
    }
    setParams((p) => { ['novo', 'epi', 'qtd'].forEach((c) => p.delete(c)); return p; }, { replace: true });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [entradas, params, epis.dados, podeEditar]);

  const abrir = (m?: Movimentacao) => {
    setEditando(m ?? null);
    setForm(m ? {
      data: m.data, tipo: m.tipo, epiId: m.epiId, funcionarioId: m.funcionarioId ?? '', quantidade: m.quantidade,
      valorUnitario: m.valorUnitario, documento: m.documento ?? '', fornecedor: m.fornecedor ?? '', observacoes: m.observacoes ?? '',
    } : vazio());
    setModal(true);
  };

  async function salvar() {
    setSalvando(true);
    try {
      const payload = { ...form, funcionarioId: form.funcionarioId || null, valorUnitario: form.valorUnitario ?? epiSel?.valorUnitario ?? null };
      if (editando) await movimentacaoApi.atualizar(editando.id, payload);
      else await movimentacaoApi.criar(payload);
      avisar(editando ? 'Movimentação atualizada.' : `${TIPO_LABEL[form.tipo]} registrada.`);
      setModal(false);
      lista.recarregar(); dash.recarregar(); epis.recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setSalvando(false);
    }
  }

  async function confirmarExclusao() {
    if (!excluir) return;
    try {
      await movimentacaoApi.excluir(excluir.id);
      avisar('Movimentação excluída e saldo estornado.');
      lista.recarregar(); dash.recarregar(); epis.recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setExcluir(null);
    }
  }

  // ---------------- colunas
  const colunas: Coluna<Movimentacao>[] = entradas ? [
    { chave: 'data', titulo: 'Data', render: (m) => data(m.data) },
    { chave: 'documento', titulo: 'NF / Pedido' },
    { chave: 'fornecedor', titulo: 'Fornecedor', render: (m) => m.fornecedor ?? '—' },
    { chave: 'epiDescricao', titulo: 'EPI', render: (m) => <strong>{m.epiDescricao}</strong> },
    { chave: 'quantidade', titulo: 'Qtd', numerica: true },
    { chave: 'valorUnitario', titulo: 'Valor unit.', numerica: true, render: (m) => moeda(m.valorUnitario) },
    { chave: 'valorTotal', titulo: 'Total', numerica: true, render: (m) => <strong>{moeda(m.valorTotal)}</strong> },
    { chave: 'registradoPor', titulo: 'Registrado por', render: (m) => m.registradoPor ?? 'Migração' },
  ] : [
    { chave: 'data', titulo: 'Data', render: (m) => data(m.data) },
    { chave: 'tipo', titulo: 'Tipo', render: (m) => <TipoBadge tipo={m.tipo} /> },
    { chave: 'funcionarioNome', titulo: 'Funcionário (requisitante)', render: (m) => (
      <span><strong>{m.funcionarioNome}</strong> <span style={{ color: 'var(--muted)' }}>· {m.funcionarioMatricula}</span></span>) },
    { chave: 'epiDescricao', titulo: 'EPI' },
    { chave: 'epiCa', titulo: 'CA', render: (m) => m.epiCa ?? '—' },
    { chave: 'quantidade', titulo: 'Qtd', numerica: true },
    { chave: 'valorUnitario', titulo: 'Valor unit.', numerica: true, render: (m) => moeda(m.valorUnitario) },
    { chave: 'valorTotal', titulo: 'Total', numerica: true, render: (m) => <strong>{moeda(m.valorTotal)}</strong> },
    { chave: 'osNumero', titulo: 'Origem', valor: (m) => m.osNumero ?? 0, render: (m) => (m.osNumero
      ? <span title={m.observacoes ?? ''} style={{ display: 'inline-flex', gap: 4, flexWrap: 'wrap', justifyContent: 'flex-end' }}>
          <span className="badge badge--info">OS {m.osNumero}</span>
          <span className={`badge ${m.metodoValidacao === 'FACIAL' ? 'badge--ok' : 'badge--alerta'}`}>
            {m.metodoValidacao === 'FACIAL' ? `Facial ${Number(m.scoreBiometrico ?? 0).toFixed(2)}` : 'Contingência'}</span>
        </span>
      : 'Avulsa') },
    { chave: 'observacoes', titulo: 'Observações', render: (m) => m.observacoes ?? '—' },
  ];

  const d = dash.dados;
  return (
    <>
      <div className="cabecalho-pagina">
        <div>
          <h2 style={{ margin: 0 }}>{entradas ? 'Entradas de EPIs' : 'Saídas de EPIs'}</h2>
          <p>{entradas
            ? 'Recebimentos de compras com nota fiscal e fornecedor — somam ao estoque.'
            : 'Entregas a funcionários, devoluções e baixas (descarte do item usado).'}</p>
        </div>
        {podeEditar && (
          <div className="acoes-cabecalho">
            {entradas && <button className="btn" onClick={() => setImportar(true)}><Upload size={16} /> Importar entrada via planilha</button>}
            <button className="btn" disabled={exportando}
              onClick={() => (entradas ? exportarPlanilha() : setExportarAberto(true))}>
              <Download size={16} /> {exportando && entradas ? 'Gerando…' : 'Exportar planilha'}
            </button>
            <button className="btn btn--primario" onClick={() => abrir()}>
              <Plus size={16} /> {entradas ? 'Nova entrada' : 'Nova saída'}
            </button>
          </div>
        )}
      </div>

      {/* ---------------- filtros do dashboard e da tabela */}
      <div className="card filtros">
        <PeriodoFiltro valor={periodo} onChange={setPeriodo} />
        <Campo label="EPI">
          <select value={epiId} onChange={(e) => setEpiId(e.target.value)}>
            <option value="">Todos</option>
            {epis.dados?.map((e) => <option key={e.id} value={e.id}>{e.descricao}</option>)}
          </select>
        </Campo>
        {!entradas && (
          <Campo label="Funcionário">
            <select value={funcionarioId} onChange={(e) => setFuncionarioId(e.target.value)}>
              <option value="">Todos</option>
              {funcs.dados?.map((f) => <option key={f.id} value={f.id}>{f.nome}</option>)}
            </select>
          </Campo>
        )}
        <Campo label="Categoria">
          <select value={categoria} onChange={(e) => setCategoria(e.target.value)}>
            <option value="">Todas</option>
            {CATEGORIAS.map((c) => <option key={c}>{c}</option>)}
          </select>
        </Campo>
      </div>

      {d && (
        <div className="kpis">
          <KpiCard rotulo={entradas ? 'Valor comprado' : 'Custo das saídas'} valor={moeda(d.valorTotal)} icone={DollarSign} />
          <KpiCard rotulo={entradas ? 'Unidades recebidas' : 'Unidades movimentadas'} valor={numero(d.quantidade)} icone={Package} cor="var(--chart-2)" />
          <KpiCard rotulo="Registros" valor={numero(d.registros)} icone={entradas ? Receipt : Hash} cor="var(--warn)" />
          <KpiCard rotulo="Valor médio por registro" valor={moeda(d.ticketMedio)} icone={FileText} cor="var(--chart-5)" />
        </div>
      )}

      {d && (
        <div className="grade-2">
          <Card titulo={entradas ? 'Unidades recebidas x entregues por mês' : 'Evolução mensal (R$)'}>
            {entradas ? <ColunasMensaisChart dados={d.porMes} /> : <TendenciaChart dados={d.porMes} inicio={periodo.inicio} fim={periodo.fim} />}
          </Card>
          {entradas ? (
            <Card titulo="Compras por fornecedor"><DonutChart dados={d.porFornecedor} /></Card>
          ) : (
            <Card titulo="Distribuição por tipo">
              <DonutChart dados={d.porTipo.map((t) => ({ ...t, nome: TIPO_LABEL[t.nome as TipoMovimentacao] }))} />
            </Card>
          )}
        </div>
      )}

      {d && (
        <div className={entradas ? '' : 'grade-2-igual'}>
          <Card titulo="EPIs com maior valor">
            <RankingChart dados={d.porEpi} />
          </Card>
          {!entradas && (
            <Card titulo="Funcionários que mais solicitaram (R$)">
              <RankingChart dados={d.porFuncionario} />
            </Card>
          )}
        </div>
      )}

      {/* ---------------- tabela */}
      <Card semPadding>
        {!entradas && (
          <div className="abas">
            {(['TODAS', ...TIPOS_SAIDA] as const).map((t) => (
              <button key={t} className={`aba ${aba === t ? 'ativa' : ''}`} onClick={() => setAba(t)}>
                {ABAS[t]}
              </button>
            ))}
          </div>
        )}
        <div className="filtros">
          <Campo label="Buscar">
            <input placeholder={entradas ? 'EPI, NF ou fornecedor' : 'EPI ou funcionário'} value={busca}
              onChange={(e) => setBusca(e.target.value)} />
          </Campo>
          {!podeEditar && (
            <button className="btn" style={{ marginLeft: 'auto' }} onClick={exportarLocal}>
              <Download size={16} /> Exportar Excel
            </button>
          )}
        </div>
        <DataTable colunas={colunas} dados={lista.dados ?? []} porPagina={null}
          rotuloContador={entradas ? ['entrada', 'entradas'] : ['movimentação', 'movimentações']}
          acoesExtras={(m) => (m.requisicaoId ? (
            <button className="btn" title="Comprovante da retirada (imprimir / PDF)" aria-label="Comprovante da retirada"
              onClick={() => requisicaoApi.buscar(m.requisicaoId!).then((r) => imprimirComprovante(r)).catch((e) => avisar(mensagemErro(e), true))}>
              <Printer size={15} />
            </button>) : null)}
          onEditar={podeEditar ? abrir : undefined}
          onExcluir={podeEditar ? setExcluir : undefined} />
      </Card>

      {/* ---------------- formulário */}
      <FormModal titulo={`${editando ? 'Editar' : 'Registrar'} ${entradas ? 'entrada' : 'saída'}`} aberto={modal}
        salvando={salvando} onFechar={() => setModal(false)} onSalvar={salvar}>
        <Campo label="Data *"><input type="date" required max={hojeISO()} value={form.data} onChange={(e) => set('data', e.target.value)} /></Campo>
        <Campo label="Tipo *">
          {entradas ? <input disabled value="Entrada (compra)" /> : (
            <select value={form.tipo} onChange={(e) => set('tipo', e.target.value as TipoMovimentacao)}>
              {TIPOS_SAIDA.map((t) => <option key={t} value={t}>{TIPO_LABEL[t]}</option>)}
            </select>
          )}
        </Campo>
        <Campo label="EPI *" inteiro>
          <select required value={form.epiId} onChange={(e) => {
            const id = Number(e.target.value);
            const epi = epis.dados?.find((x) => x.id === id);
            setForm((f) => ({ ...f, epiId: id, valorUnitario: epi?.valorUnitario ?? null }));
          }}>
            <option value="">Selecione…</option>
            {epis.dados?.map((e) => (
              <option key={e.id} value={e.id}>{e.codigo} · {e.descricao} (saldo {e.saldoAtual}{e.saldoReservado ? ` · disp. ${e.saldoDisponivel}` : ''})</option>
            ))}
          </select>
        </Campo>
        {!entradas && (
          <Campo label="Funcionário requisitante *" inteiro>
            <select required value={form.funcionarioId ?? ''} onChange={(e) => set('funcionarioId', Number(e.target.value))}>
              <option value="">Selecione…</option>
              {funcs.dados?.map((f) => <option key={f.id} value={f.id}>{f.matricula} · {f.nome} — {f.cargo}</option>)}
            </select>
          </Campo>
        )}
        <Campo label="Quantidade *">
          <input type="number" min={1} required value={form.quantidade} onChange={(e) => set('quantidade', Number(e.target.value))} />
        </Campo>
        <Campo label="Valor unitário (R$)">
          <input type="number" min={0} step="0.01" value={form.valorUnitario ?? ''}
            onChange={(e) => set('valorUnitario', e.target.value === '' ? null : Number(e.target.value))} />
        </Campo>
        {entradas && (
          <>
            <Campo label="Nota fiscal / Pedido *"><input required value={form.documento} onChange={(e) => set('documento', e.target.value)} /></Campo>
            <Campo label="Fornecedor"><input value={form.fornecedor} onChange={(e) => set('fornecedor', e.target.value)} /></Campo>
          </>
        )}
        <Campo label="Total" inteiro>
          <input disabled value={moeda((form.valorUnitario ?? 0) * (form.quantidade || 0))} />
        </Campo>
        {form.tipo === 'ENTREGA' && epiSel && form.quantidade > (epiSel.saldoDisponivel ?? epiSel.saldoAtual) && (
          <div className="alerta alerta--estoque inteiro">
            Saldo insuficiente: disponível {epiSel.saldoDisponivel ?? epiSel.saldoAtual}{epiSel.saldoReservado ? ` (${epiSel.saldoReservado} reservado p/ OS)` : ''}. Registre uma entrada antes da entrega.
          </div>
        )}
        <Campo label="Observações" inteiro>
          <textarea rows={2} placeholder={entradas ? '' : 'Ex.: botina com rasgo na lateral, lote vencido…'}
            value={form.observacoes} onChange={(e) => set('observacoes', e.target.value)} />
        </Campo>
      </FormModal>

      {podeEditar && entradas && (
        <ModalImportacaoPlanilha modulo="entradas" aberto={importar} onFechar={() => setImportar(false)}
          onImportado={() => { lista.recarregar(); dash.recarregar(); epis.recarregar(); }} />
      )}
      {podeEditar && !entradas && (
        <ModalExportarSaidas aberto={exportarAberto} exportando={exportando} onFechar={() => setExportarAberto(false)}
          periodo={`${data(periodo.inicio)} a ${data(periodo.fim)}`} tipos={tipos.map((t) => TIPO_LABEL[t]).join(', ')}
          onExportar={exportarPlanilha} />
      )}

      <ConfirmDialog aberto={!!excluir} onCancelar={() => setExcluir(null)} onConfirmar={confirmarExclusao}
        mensagem={<>Excluir {excluir && TIPO_LABEL[excluir.tipo].toLowerCase()} de <strong>{excluir?.quantidade}× {excluir?.epiDescricao}</strong>
          {excluir?.funcionarioNome ? <> para {excluir.funcionarioNome}</> : null}? O saldo do estoque será estornado.</>} />
    </>
  );
}

/** Relatório de saídas: período e filtros da tela + setor/equipe e encarregado que solicitou. */
function ModalExportarSaidas({ aberto, exportando, periodo, tipos, onFechar, onExportar }: {
  aberto: boolean; exportando: boolean; periodo: string; tipos: string; onFechar: () => void;
  onExportar: (extra: { setor?: string; encarregadoId?: number }) => void;
}) {
  const [setor, setSetor] = useState('');
  const [encarregadoId, setEncarregadoId] = useState('');
  const setores = useCarregar(() => (aberto ? requisicaoApi.setores() : Promise.resolve([] as string[])), [aberto]);
  const encarregados = useCarregar(() => (aberto ? planilhaApi.encarregados() : Promise.resolve([])), [aberto]);
  const opcoesSetor = useMemo(() => [...new Set([...EQUIPES, ...(setores.dados ?? [])])].sort(), [setores.dados]);
  return (
    <Modal titulo="Exportar relatório de saídas" aberto={aberto} onFechar={onFechar}
      rodape={<>
        <button className="btn" onClick={onFechar}>Cancelar</button>
        <button className="btn btn--primario" disabled={exportando}
          onClick={() => onExportar({ setor: setor || undefined, encarregadoId: encarregadoId ? Number(encarregadoId) : undefined })}>
          <Download size={16} /> {exportando ? 'Gerando…' : 'Exportar .xlsx'}
        </button>
      </>}>
      <div className="form-grade">
        <Campo label="Setor / equipe">
          <select value={setor} onChange={(e) => setSetor(e.target.value)}>
            <option value="">Todos</option>
            {opcoesSetor.map((s) => <option key={s}>{s}</option>)}
          </select>
        </Campo>
        <Campo label="Encarregado solicitante">
          <select value={encarregadoId} onChange={(e) => setEncarregadoId(e.target.value)}>
            <option value="">Todos</option>
            {encarregados.dados?.map((u) => <option key={u.id} value={u.id}>{u.nome}{u.setor ? ` · ${u.setor}` : ''}</option>)}
          </select>
        </Campo>
      </div>
      <p className="importacao__dica" style={{ marginTop: 12 }}>
        Também valem os filtros da tela: período {periodo}, tipos ({tipos}), EPI, funcionário, categoria e busca.
        O arquivo traz data, item, quantidade, valor unitário e total, colaborador, setor/equipe, encarregado solicitante
        e se a solicitação tinha foto anexada.
      </p>
    </Modal>
  );
}
