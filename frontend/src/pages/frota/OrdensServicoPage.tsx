import { useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { AlertTriangle, CheckCircle2, ClipboardCheck, Clock, DollarSign, Download, Package, PackageCheck, Plus, Timer, Wrench } from 'lucide-react';
import { epiApi, funcionarioApi, ordemApi, veiculoApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { useCarregar } from '@/hooks/useCarregar';
import { useAuth } from '@/context/AuthContext';
import { useToast } from '@/components/ui/Toast';
import KpiCard from '@/components/ui/KpiCard';
import Card from '@/components/ui/Card';
import DataTable, { type Coluna } from '@/components/ui/DataTable';
import { Campo, ConfirmDialog, FormModal, Modal } from '@/components/ui/Modal';
import { StatusOSBadge } from '@/components/ui/Badges';
import PeriodoFiltro from '@/components/ui/PeriodoFiltro';
import { DonutChart, RankingChart } from '@/components/charts/Charts';
import { PRIORIDADE_LABEL, STATUS_OS_LABEL, type OrdemForm, type OrdemServico, type StatusOS } from '@/types/frota';
import {
  MateriaisOS, RascunhoRequisicao, ResumoCustoPecas, paraPayload, rascunhoVazio, validarRascunho, type RascunhoReq,
} from '@/components/requisicao/RequisicaoMateriais';
import type { Requisicao } from '@/types/requisicao';
import { data, hojeISO, isoMenosMeses, moeda, numero, semVazios } from '@/utils/format';
import { exportarXlsx } from '@/utils/xlsx';

const ABERTAS: StatusOS[] = ['PENDENTE', 'EM_ANDAMENTO'];

/** Ordens de serviço de manutenção: abertura, execução, conclusão e custos. */
export default function OrdensServicoPage() {
  const { podeFrota: podeEditar, podeAbrirOS, podeReservar, podeRetirar } = useAuth();
  const avisar = useToast();
  const navigate = useNavigate();
  // OS podem ficar abertas por meses: o filtro padrão olha 24 meses de aberturas
  const [periodo, setPeriodo] = useState({ inicio: isoMenosMeses(23), fim: hojeISO() });
  const [aba, setAba] = useState<StatusOS | 'TODAS' | 'ABERTAS'>('TODAS');
  const [veiculoId, setVeiculoId] = useState('');
  const [busca, setBusca] = useState('');

  const filtro = { ...periodo, veiculoId: veiculoId || undefined, busca: busca || undefined };
  const chave = JSON.stringify(filtro);
  const todas = useCarregar(() => ordemApi.listar(filtro), [chave]);
  const veiculos = useCarregar(() => veiculoApi.listar(), []);
  // dados da requisição de materiais (carregados ao abrir o formulário)
  const [epis, setEpis] = useState<Awaited<ReturnType<typeof epiApi.listar>>>([]);
  const [funcs, setFuncs] = useState<Awaited<ReturnType<typeof funcionarioApi.listar>>>([]);
  const [reqs, setReqs] = useState<Requisicao[]>([]);
  const [rascunho, setRascunho] = useState<RascunhoReq>(rascunhoVazio);
  // modal "Materiais" (gestão de requisições sem editar a OS)
  const [materiais, setMateriais] = useState<OrdemServico | null>(null);
  const l = todas.dados ?? [];
  const lista = aba === 'TODAS' ? l : aba === 'ABERTAS' ? l.filter((o) => ABERTAS.includes(o.status)) : l.filter((o) => o.status === aba);

  const vazio = (): OrdemForm => ({
    numero: '', dataAbertura: hojeISO(), solicitante: '', descricao: '', veiculoId: '', tipo: 'CORRETIVA', status: 'PENDENTE',
    prioridade: 3, dataConclusao: '', custoPecasExterno: '', custoMaoObra: '', observacoes: '',
  });
  const [form, setForm] = useState<OrdemForm>(vazio);
  const [editando, setEditando] = useState<OrdemServico | null>(null);
  const [modal, setModal] = useState(false);
  const [salvando, setSalvando] = useState(false);
  const [excluir, setExcluir] = useState<OrdemServico | null>(null);
  const set = <K extends keyof OrdemForm>(k: K, v: OrdemForm[K]) => setForm((f) => ({ ...f, [k]: v }));

  const abrir = (o?: OrdemServico, concluir?: boolean) => {
    setEditando(o ?? null);
    setForm(o ? {
      numero: o.numero, dataAbertura: o.dataAbertura, solicitante: o.solicitante, descricao: o.descricao, veiculoId: o.veiculoId,
      tipo: o.tipo, status: concluir ? 'CONCLUIDA' : o.status, prioridade: o.prioridade ?? '',
      dataConclusao: concluir ? hojeISO() : o.dataConclusao ?? '', custoPecasExterno: o.custoPecasExterno || '', custoMaoObra: o.custoMaoObra || '',
      observacoes: o.observacoes ?? '',
    } : vazio());
    setRascunho(rascunhoVazio());
    setReqs([]);
    setModal(true);
    carregarApoio();
  };

  async function carregarApoio() {
    try {
      const [e, f] = await Promise.all([epiApi.listar(), funcionarioApi.listar({ ativo: true })]);
      setEpis(e); setFuncs(f);
    } catch (e) {
      avisar(mensagemErro(e), true);
    }
  }

  /** Materiais mudaram (painel da OS): atualiza saldos, custos e a lista sem fechar o formulário. */
  function materiaisAlterados(l: Requisicao[]) {
    setReqs(l);
    epiApi.listar().then(setEpis).catch(() => undefined);
    todas.recarregar();
  }

  function abrirMateriais(o: OrdemServico) {
    setMateriais(o);
    setReqs([]);
    carregarApoio();
  }

  async function salvar() {
    const aberta = ABERTAS.includes(form.status);
    // só a abertura usa o rascunho; na edição os materiais são geridos (na hora) pelo painel
    const problema = aberta && !editando ? validarRascunho(rascunho, epis, undefined, podeReservar) : '';
    if (problema) { avisar(problema, true); return; }
    setSalvando(true);
    try {
      const requisicao = aberta && !editando ? paraPayload(rascunho) : null;
      const payload = { ...semVazios(form), requisicao } as never;
      const r = editando ? await ordemApi.atualizar(editando.id, payload) : await ordemApi.criar(payload);
      const liberadas = editando && !aberta ? reqsAtivas : 0;
      avisar((editando ? `OS ${r.numero} atualizada.` : `OS ${r.numero} aberta.`)
        + (requisicao ? (podeReservar ? ' Materiais reservados: aguardando retirada no almoxarifado.' : ' Materiais solicitados: aguardando aprovação.') : '')
        + (liberadas ? ` ${liberadas} requisição(ões) não retirada(s) cancelada(s) e reserva liberada.` : ''));
      setModal(false);
      todas.recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setSalvando(false);
    }
  }

  async function confirmarExclusao() {
    if (!excluir) return;
    try {
      await ordemApi.excluir(excluir.id);
      avisar(`OS ${excluir.numero} excluída.`);
      todas.recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setExcluir(null);
    }
  }

  // ---------------- custo de peças (estimado x real)
  const reqsAtivas = reqs.filter((r) => r.status === 'SOLICITADA' || r.status === 'AGUARDANDO_RETIRADA').length;
  const custoForm = useMemo(() => {
    const externo = Number(form.custoPecasExterno || 0);
    if (editando && reqs.length) {
      return {
        externo,
        baixado: reqs.filter((r) => r.status === 'RETIRADO').reduce((s, r) => s + (r.valorTotal ?? 0), 0),
        reservado: reqs.filter((r) => r.status === 'SOLICITADA' || r.status === 'AGUARDANDO_RETIRADA').reduce((s, r) => s + r.valorEstimado, 0),
      };
    }
    if (editando) return { externo, baixado: editando.custoPecasAlmoxarifado, reservado: editando.custoPecasReservado };
    const reservado = rascunho.linhas.reduce((s, l) => s + (epis.find((e) => e.id === l.epiId)?.valorUnitario ?? 0) * (l.quantidade || 0), 0);
    return { externo, baixado: 0, reservado };
  }, [form.custoPecasExterno, editando, reqs, rascunho, epis]);
  const solicitante = !podeEditar; // perfil SOLICITANTE: só relata o problema

  // ---------------- indicadores
  const abertas = l.filter((o) => ABERTAS.includes(o.status));
  const concluidas = l.filter((o) => o.status === 'CONCLUIDA');
  const custo = l.reduce((s, o) => s + o.custoTotal, 0);
  const tempoMedio = concluidas.length ? concluidas.reduce((s, o) => s + o.diasAberto, 0) / concluidas.length : null;
  const porStatus = (Object.keys(STATUS_OS_LABEL) as StatusOS[]).map((s) => ({
    id: null, nome: STATUS_OS_LABEL[s], quantidade: l.filter((o) => o.status === s).length, valor: null,
  }));
  const porFrota = useMemo(() => {
    const g = new Map<string, { id: number; nome: string; quantidade: number; valor: number }>();
    l.forEach((o) => {
      const k = `F-${o.frotaNumero} · ${o.equipamento}`;
      const it = g.get(k) ?? { id: o.veiculoId, nome: k, quantidade: 0, valor: 0 };
      it.quantidade += 1; it.valor += o.custoTotal;
      g.set(k, it);
    });
    return [...g.values()].sort((a, b) => b.quantidade - a.quantidade).slice(0, 10);
  }, [l]);

  const colunas: Coluna<OrdemServico>[] = [
    { chave: 'numero', titulo: 'OS', numerica: true, render: (o) => <strong>{o.numero}</strong> },
    { chave: 'dataAbertura', titulo: 'Abertura', render: (o) => data(o.dataAbertura) },
    { chave: 'diasAberto', titulo: 'Dias', numerica: true, render: (o) => (
      <span style={{ color: ABERTAS.includes(o.status) && o.diasAberto > 30 ? 'var(--danger)' : undefined, fontWeight: 600 }}>{o.diasAberto}</span>) },
    { chave: 'solicitante', titulo: 'Solicitante' },
    { chave: 'descricao', titulo: 'Descrição do serviço', render: (o) => <strong>{o.descricao}</strong> },
    { chave: 'frotaNumero', titulo: 'Equipamento', valor: (o) => Number(o.frotaNumero), render: (o) => `F-${o.frotaNumero} · ${o.equipamento}` },
    { chave: 'tipo', titulo: 'Tipo', render: (o) => (o.tipo === 'PREVENTIVA' ? 'Preventiva' : 'Corretiva') },
    { chave: 'prioridade', titulo: 'Prioridade', render: (o) => (o.prioridade ? (
      <span className={`badge ${o.prioridade === 1 ? 'badge--perigo' : o.prioridade === 2 ? 'badge--alerta' : 'badge--neutro'}`}>
        {PRIORIDADE_LABEL[o.prioridade]}</span>) : '—') },
    { chave: 'status', titulo: 'Status', render: (o) => (
      <span style={{ display: 'inline-flex', gap: 4, flexWrap: 'wrap' }}>
        <StatusOSBadge status={o.status} />
        {o.requisicoesPendentes > 0 && <span className="badge badge--info" title="Requisições com itens reservados, aguardando retirada">
          <PackageCheck size={12} /> {o.requisicoesPendentes} p/ retirar</span>}
        {o.requisicoesAguardandoAprovacao > 0 && <span className="badge badge--alerta" title="Solicitações de materiais aguardando aprovação">
          <ClipboardCheck size={12} /> {o.requisicoesAguardandoAprovacao} p/ aprovar</span>}
      </span>) },
    { chave: 'dataConclusao', titulo: 'Conclusão', render: (o) => data(o.dataConclusao) },
    { chave: 'custoTotal', titulo: 'Custo', numerica: true, render: (o) => (
      <span title={`Peças ${moeda(o.custoPecas)} (almox. ${moeda(o.custoPecasAlmoxarifado)} + externas ${moeda(o.custoPecasExterno)}) + mão de obra ${moeda(o.custoMaoObra)}`}>
        {o.custoTotal ? moeda(o.custoTotal) : '—'}
        {o.custoPecasReservado > 0 && <span className="celula-sub">+{moeda(o.custoPecasReservado)} reservado</span>}
      </span>) },
  ];

  return (
    <>
      <div className="cabecalho-pagina">
        <div>
          <h2 style={{ margin: 0 }}>Ordens de Serviço</h2>
          <p>Abertura, acompanhamento e fechamento das manutenções preventivas e corretivas.</p>
        </div>
        {podeAbrirOS && <button className="btn btn--primario" onClick={() => abrir()}><Plus size={16} /> Abrir OS</button>}
      </div>

      <div className="card filtros">
        <PeriodoFiltro valor={periodo} onChange={setPeriodo} />
        <Campo label="Equipamento">
          <select value={veiculoId} onChange={(e) => setVeiculoId(e.target.value)}>
            <option value="">Todos</option>
            {veiculos.dados?.map((v) => <option key={v.id} value={v.id}>F-{v.frotaNumero} · {v.equipamento}</option>)}
          </select>
        </Campo>
      </div>

      <div className="kpis">
        <KpiCard rotulo="OS abertas" valor={numero(abertas.length)} icone={Wrench} rodape="Pendentes + em andamento" />
        <KpiCard rotulo="Em andamento" valor={numero(l.filter((o) => o.status === 'EM_ANDAMENTO').length)} icone={Clock} cor="var(--info)" />
        <KpiCard rotulo="Concluídas" valor={numero(concluidas.length)} icone={CheckCircle2} cor="var(--chart-2)" />
        <KpiCard rotulo="Urgentes abertas" valor={numero(abertas.filter((o) => o.prioridade === 1).length)} icone={AlertTriangle} cor="var(--danger)" />
        <KpiCard rotulo="Tempo médio de conclusão" valor={tempoMedio == null ? '—' : `${tempoMedio.toFixed(1)} dias`} icone={Timer} cor="var(--warn)"
          rodape={abertas.length ? `Abertas há ${Math.round(abertas.reduce((s, o) => s + o.diasAberto, 0) / abertas.length)} dias em média` : undefined} />
        <KpiCard rotulo="Custo de manutenção" valor={moeda(custo)} icone={DollarSign} cor="var(--chart-5)" rodape="Peças + mão de obra" />
      </div>

      <div className="grade-2">
        <Card titulo="OS por equipamento" subtitulo="Quantidade no período">
          <RankingChart campo="quantidade" dados={porFrota} />
        </Card>
        <Card titulo="OS por status">
          <DonutChart campo="quantidade" dados={porStatus} cores={['var(--warn)', 'var(--info)', 'var(--chart-1)', 'var(--muted)']} />
        </Card>
      </div>

      <Card semPadding>
        <div className="abas">
          {([['TODAS', 'Todas'], ['ABERTAS', 'Abertas'], ['PENDENTE', 'Pendentes'], ['EM_ANDAMENTO', 'Em andamento'],
            ['CONCLUIDA', 'Concluídas'], ['CANCELADA', 'Canceladas']] as const).map(([k, t]) => (
            <button key={k} className={`aba ${aba === k ? 'ativa' : ''}`} onClick={() => setAba(k)}>{t}</button>
          ))}
        </div>
        <div className="filtros">
          <Campo label="Buscar">
            <input placeholder="Nº, descrição ou solicitante" value={busca} onChange={(e) => setBusca(e.target.value)} />
          </Campo>
          <button className="btn" style={{ marginLeft: 'auto' }} onClick={() => exportarXlsx('ordens-servico', lista.map((o) => ({
            'OS': o.numero, 'Abertura': o.dataAbertura, 'Dias em aberto': o.diasAberto, 'Solicitante': o.solicitante,
            'Descrição': o.descricao, 'Frota': o.frotaNumero, 'Equipamento': o.equipamento,
            'Tipo': o.tipo === 'PREVENTIVA' ? 'Preventiva' : 'Corretiva', 'Prioridade': o.prioridade ? PRIORIDADE_LABEL[o.prioridade] : null,
            'Status': STATUS_OS_LABEL[o.status], 'Conclusão': o.dataConclusao,
            'Peças almoxarifado': o.custoPecasAlmoxarifado, 'Peças compras externas': o.custoPecasExterno, 'Custo de peças': o.custoPecas,
            'Custo de mão de obra': o.custoMaoObra, 'Custo total': o.custoTotal, 'Reservado (estimativa)': o.custoPecasReservado,
            'Requisições p/ retirar': o.requisicoesPendentes, 'Solicitações p/ aprovar': o.requisicoesAguardandoAprovacao,
            'Observações': o.observacoes,
          })), { aba: 'Ordens de serviço' })}>
            <Download size={16} /> Exportar Excel
          </button>
        </div>
        <DataTable colunas={colunas} dados={lista} vazio="Nenhuma OS no filtro. Use “Abrir OS” para registrar uma manutenção."
          acoesExtras={podeAbrirOS ? (o) => (
            <>
              <button className="btn" title="Materiais / peças da OS" aria-label="Materiais da OS" onClick={() => abrirMateriais(o)}>
                <Package size={15} />
              </button>
              {podeRetirar && o.requisicoesPendentes > 0 && (
                <button className="btn" title="Atender retirada no almoxarifado" aria-label="Atender retirada"
                  onClick={() => navigate(`/retirada?os=${o.id}`)}><PackageCheck size={15} /></button>
              )}
              {podeEditar && ABERTAS.includes(o.status) && (
                <button className="btn" title="Concluir OS" aria-label="Concluir OS" onClick={() => abrir(o, true)}><CheckCircle2 size={15} /></button>
              )}
            </>) : undefined}
          onEditar={podeEditar ? (o) => abrir(o) : undefined}
          onExcluir={podeEditar ? setExcluir : undefined} />
      </Card>

      <FormModal largo titulo={editando ? `OS ${editando.numero}` : 'Abrir ordem de serviço'} aberto={modal}
        salvando={salvando} onFechar={() => setModal(false)} onSalvar={salvar}>
        {solicitante && (
          <div className="inteiro alerta" style={{ background: 'var(--brand-soft)' }}>
            Você está <strong>relatando um problema</strong>: a OS será aberta como <strong>Pendente</strong> e a manutenção
            define diagnóstico, custos e reservas. Materiais pedidos aguardam aprovação.
          </div>
        )}
        {!solicitante && (
          <Campo label="Nº da OS">
            <input type="number" min={1} placeholder="Automático" value={form.numero} onChange={(e) => set('numero', e.target.value === '' ? '' : Number(e.target.value))} />
          </Campo>
        )}
        <Campo label="Data de abertura *"><input type="date" required max={hojeISO()} value={form.dataAbertura} onChange={(e) => set('dataAbertura', e.target.value)} /></Campo>
        <Campo label="Equipamento *" inteiro>
          <select required value={form.veiculoId} onChange={(e) => set('veiculoId', e.target.value === '' ? '' : Number(e.target.value))}>
            <option value="">Selecione…</option>
            {veiculos.dados?.filter((v) => v.ativo || v.id === form.veiculoId).map((v) => (
              <option key={v.id} value={v.id}>F-{v.frotaNumero} · {v.equipamento}{v.placa ? ` · ${v.placa}` : ''}</option>
            ))}
          </select>
        </Campo>
        <Campo label="Solicitante *"><input required value={form.solicitante} onChange={(e) => set('solicitante', e.target.value)} /></Campo>
        <Campo label="Tipo">
          <select value={form.tipo} onChange={(e) => set('tipo', e.target.value as OrdemForm['tipo'])}>
            <option value="CORRETIVA">Corretiva</option><option value="PREVENTIVA">Preventiva (registra revisão ao concluir)</option>
          </select>
        </Campo>
        <Campo label={form.tipo === 'CORRETIVA' ? 'Descrição do problema / serviço *' : 'Descrição do serviço *'} inteiro>
          <textarea required rows={2} value={form.descricao} onChange={(e) => set('descricao', e.target.value)}
            placeholder={form.tipo === 'CORRETIVA' ? 'O que aconteceu? O diagnóstico e as peças podem ser definidos depois.' : undefined} />
        </Campo>
        <Campo label="Prioridade">
          <select value={form.prioridade} onChange={(e) => set('prioridade', e.target.value === '' ? '' : Number(e.target.value))}>
            <option value="">Sem prioridade</option>
            {[1, 2, 3].map((p) => <option key={p} value={p}>{PRIORIDADE_LABEL[p]}</option>)}
          </select>
        </Campo>
        <Campo label="Status">
          {solicitante ? <input disabled value="Pendente (aguardando manutenção)" /> : (
            <select value={form.status} onChange={(e) => {
              const st = e.target.value as StatusOS;
              setForm((f) => ({ ...f, status: st, dataConclusao: st === 'CONCLUIDA' && !f.dataConclusao ? hojeISO() : f.dataConclusao }));
            }}>
              {(Object.keys(STATUS_OS_LABEL) as StatusOS[]).map((s) => <option key={s} value={s}>{STATUS_OS_LABEL[s]}</option>)}
            </select>
          )}
        </Campo>
        {(form.status === 'CONCLUIDA' || form.status === 'CANCELADA') && (
          <Campo label="Data de conclusão">
            <input type="date" min={form.dataAbertura} max={hojeISO()} value={form.dataConclusao} onChange={(e) => set('dataConclusao', e.target.value)} />
          </Campo>
        )}
        {editando && !ABERTAS.includes(form.status) && reqsAtivas > 0 && (
          <div className="inteiro alerta alerta--ca">
            <AlertTriangle size={18} style={{ flexShrink: 0 }} />
            <span>Ao salvar, {reqsAtivas} requisição(ões) ainda não retirada(s) serão <strong>canceladas</strong> e as reservas liberadas no estoque.</span>
          </div>
        )}
        {!solicitante && (
          <>
            <Campo label="Compras externas / avulsas (R$)">
              <input type="number" min={0} step="0.01" inputMode="decimal" placeholder="0,00" value={form.custoPecasExterno}
                onChange={(e) => set('custoPecasExterno', e.target.value === '' ? '' : Number(e.target.value))} />
            </Campo>
            <Campo label="Custo de mão de obra (R$)">
              <input type="number" min={0} step="0.01" inputMode="decimal" placeholder="0,00" value={form.custoMaoObra}
                onChange={(e) => set('custoMaoObra', e.target.value === '' ? '' : Number(e.target.value))} />
            </Campo>
            <ResumoCustoPecas {...custoForm} />
            <p className="inteiro secao-form__sub" style={{ margin: '-4px 0 0' }}>
              Peças do almoxarifado entram no custo <strong>automaticamente</strong> quando são retiradas (valor do estoque).
              Informe acima só o que foi comprado fora.
            </p>
          </>
        )}
        <Campo label="Observações" inteiro><textarea rows={2} value={form.observacoes} onChange={(e) => set('observacoes', e.target.value)} /></Campo>
        {editando ? (
          <MateriaisOS ordem={{ id: editando.id, numero: editando.numero, aberta: ABERTAS.includes(editando.status) }}
            epis={epis} funcionarios={funcs} podeReservar={podeReservar} podeRetirar={podeRetirar} onAlterado={materiaisAlterados} onLista={setReqs} />
        ) : (
          <RascunhoRequisicao valor={rascunho} onChange={setRascunho} epis={epis} funcionarios={funcs}
            podeReservar={podeReservar} bloqueada={!ABERTAS.includes(form.status)} />
        )}
      </FormModal>

      <Modal largo titulo={`Materiais · OS ${materiais?.numero ?? ''}`} aberto={!!materiais} onFechar={() => setMateriais(null)}
        rodape={<button className="btn" onClick={() => setMateriais(null)}>Fechar</button>}>
        {materiais && (
          <div className="atendimento">
            <div className="card__sub">{materiais.descricao} · F-{materiais.frotaNumero} · {materiais.equipamento} · <StatusOSBadge status={materiais.status} /></div>
            <ResumoCustoPecas externo={materiais.custoPecasExterno}
              baixado={reqs.length ? reqs.filter((r) => r.status === 'RETIRADO').reduce((s, r) => s + (r.valorTotal ?? 0), 0) : materiais.custoPecasAlmoxarifado}
              reservado={reqs.length ? reqs.filter((r) => r.status === 'SOLICITADA' || r.status === 'AGUARDANDO_RETIRADA').reduce((s, r) => s + r.valorEstimado, 0) : materiais.custoPecasReservado} />
            <MateriaisOS ordem={{ id: materiais.id, numero: materiais.numero, aberta: ABERTAS.includes(materiais.status) }}
              epis={epis} funcionarios={funcs} podeReservar={podeReservar} podeRetirar={podeRetirar} onAlterado={materiaisAlterados} onLista={setReqs} />
          </div>
        )}
      </Modal>

      <ConfirmDialog aberto={!!excluir} onCancelar={() => setExcluir(null)} onConfirmar={confirmarExclusao}
        mensagem={<>Excluir a <strong>OS {excluir?.numero}</strong> ({excluir?.descricao})?</>} />
    </>
  );
}
