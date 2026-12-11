import { useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Ban, Check, Download, PackageCheck, PackagePlus, Send, Users, X } from 'lucide-react';
import { epiApi, funcionarioApi, requisicaoApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { useAuth } from '@/context/AuthContext';
import { useCarregar } from '@/hooks/useCarregar';
import { useToast } from '@/components/ui/Toast';
import Card from '@/components/ui/Card';
import DataTable from '@/components/ui/DataTable';
import { Campo } from '@/components/ui/Modal';
import { EditorItens, novaLinha, paraPayload, validarRascunho, type RascunhoReq } from '@/components/requisicao/RequisicaoMateriais';
import FotosUpload, { type FotoSelecionada } from '@/components/requisicao/FotosUpload';
import FotosAnexadas from '@/components/requisicao/FotosAnexadas';
import {
  STATUS_REQ_BADGE, STATUS_REQ_LABEL, TIPO_REQ_LABEL, type Requisicao, type StatusRequisicao, type TipoRequisicao,
} from '@/types/requisicao';
import { hojeISO, moeda } from '@/utils/format';
import { exportarXlsx } from '@/utils/xlsx';

const dataHora = (iso: string | null) => (iso ? new Date(iso).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' }) : '—');
const inicioDoMes = () => hojeISO().slice(0, 8) + '01';

/**
 * Solicitações de EPI/material das equipes de obra.
 *  - ENCARREGADO: pede para um colaborador da PRÓPRIA equipe, com fotos do EPI a trocar, e acompanha o status.
 *    Não vê valores: a API não os envia e esta tela não desenha nenhum R$.
 *  - Almoxarifado/gestão: confere as fotos, aprova (reserva) ou rejeita, encaminha para a retirada biométrica e
 *    consulta as saídas por equipe/encarregado no período (justificativa de meses com gasto elevado).
 */
export default function SolicitacoesPage() {
  const { encarregado } = useAuth();
  return encarregado ? <VisaoEncarregado /> : <VisaoAlmoxarifado />;
}

// ===================================================================== cartão de uma solicitação
function CartaoSolicitacao({ r, acoes }: { r: Requisicao; acoes?: React.ReactNode }) {
  const { podeVerValores } = useAuth();
  return (
    <div className={`req-card req-card--${r.status.toLowerCase()}`}>
      <div className="req-card__topo">
        <strong>Solicitação #{r.id} · {TIPO_REQ_LABEL[r.tipo]}</strong>
        <span className={`badge ${STATUS_REQ_BADGE[r.status]}`}>{STATUS_REQ_LABEL[r.status]}</span>
      </div>
      <div className="req-card__meta">
        Para <strong>{r.funcionarioAutorizadoNome ?? '—'}</strong>
        {r.funcionarioAutorizadoMatricula && <> (mat. {r.funcionarioAutorizadoMatricula})</>}
        {r.setor && <> · {r.setor}</>} · aberta por {r.criadoPor ?? '—'} em {dataHora(r.criadoEm)}
      </div>
      <ul className="req-card__itens">
        {r.itens.map((i) => (
          <li key={i.id}><strong>{i.quantidade}×</strong> {i.epiDescricao}{' '}
            <span className="req-card__meta">· {i.epiCodigo}{i.epiCa ? ` · CA ${i.epiCa}` : ''}{podeVerValores && <> · {moeda(i.valorTotal)}</>}</span>
          </li>
        ))}
      </ul>
      {r.observacoes && <div className="req-card__meta">Obs. para o almoxarifado: <em>{r.observacoes}</em></div>}
      <FotosAnexadas r={r} />
      <div className="req-card__meta">
        {r.status === 'RETIRADO' && <>Retirado por <strong>{r.retiradoPorNome}</strong> em {dataHora(r.retiradoEm)}
          {podeVerValores && <> · <strong>{moeda(r.valorTotal)}</strong></>}</>}
        {r.status === 'AGUARDANDO_RETIRADA' && <>Aprovada{r.analisadoPor ? ` por ${r.analisadoPor}` : ''}: o colaborador já pode retirar no almoxarifado.
          {podeVerValores && <> · estimado {moeda(r.valorEstimado)}</>}</>}
        {r.status === 'SOLICITADA' && <>Aguardando análise do almoxarifado.{podeVerValores && <> · estimado {moeda(r.valorEstimado)}</>}</>}
        {(r.status === 'REJEITADA' || r.status === 'CANCELADA') && <>{r.status === 'REJEITADA' ? `Rejeitada por ${r.analisadoPor ?? '—'}` : `Cancelada por ${r.canceladoPor ?? '—'}`}
          {r.motivoCancelamento && <> · motivo: <em>{r.motivoCancelamento}</em></>}</>}
      </div>
      {acoes && <div className="req-card__botoes">{acoes}</div>}
    </div>
  );
}

// ===================================================================== formulário de nova solicitação
/**
 * Mesmo formulário para os dois lados:
 *  - encarregado: o servidor só devolve a equipe dele; vira "Aguardando aprovação" (sem reserva) e não mostra R$.
 *  - almoxarifado (ADMIN/ALMOXARIFE): escolhe a equipe e o colaborador; os itens já ficam reservados.
 */
function FormSolicitacao({ almoxarifado, onEnviada }: { almoxarifado?: boolean; onEnviada: () => void }) {
  const avisar = useToast();
  const epis = useCarregar(() => epiApi.listar(), []);
  const colaboradores = useCarregar(() => funcionarioApi.listar({ ativo: true }), []);
  const setores = useCarregar(() => (almoxarifado ? requisicaoApi.setores() : Promise.resolve([] as string[])), [almoxarifado]);

  const vazio = (): RascunhoReq => ({ linhas: [novaLinha()], funcionarioAutorizadoId: '', observacoes: '' });
  const [rascunho, setRascunho] = useState<RascunhoReq>(vazio);
  const [equipe, setEquipe] = useState('');
  const [tipo, setTipo] = useState<TipoRequisicao>('TROCA');
  const [fotos, setFotos] = useState<FotoSelecionada[]>([]);
  const [enviando, setEnviando] = useState(false);

  // almoxarifado: só colaboradores da equipe escolhida (a solicitação fica registrada nessa equipe)
  const lista = (colaboradores.dados ?? []).filter((f) => !almoxarifado || (equipe !== '' && f.setor === equipe));

  async function enviar() {
    const payload = paraPayload(rascunho);
    if (almoxarifado && !equipe) { avisar('Selecione a equipe.', true); return; }
    if (rascunho.funcionarioAutorizadoId === '') { avisar('Selecione o colaborador que vai receber.', true); return; }
    if (!payload) { avisar('Selecione ao menos um item do almoxarifado.', true); return; }
    // o almoxarifado reserva na hora: aí o saldo disponível precisa cobrir o pedido
    const problema = validarRascunho(rascunho, epis.dados ?? [], undefined, !!almoxarifado);
    if (problema) { avisar(problema, true); return; }
    if (tipo === 'TROCA' && !fotos.length) { avisar('Para troca, anexe ao menos uma foto do EPI atual.', true); return; }
    setEnviando(true);
    try {
      const r = await requisicaoApi.solicitar({
        itens: payload.itens, funcionarioId: Number(rascunho.funcionarioAutorizadoId), tipo, observacoes: payload.observacoes,
      }, fotos.map((f) => f.arquivo));
      avisar(almoxarifado ? `Requisição #${r.id} registrada: itens reservados para retirada.` : `Solicitação #${r.id} enviada ao almoxarifado.`);
      fotos.forEach((f) => URL.revokeObjectURL(f.url));
      setFotos([]);
      setRascunho(vazio());
      epis.recarregar();
      onEnviada();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setEnviando(false);
    }
  }

  const semEquipe = !almoxarifado && !colaboradores.carregando && !lista.length;

  return (
    <form className="form-grade" onSubmit={(e) => { e.preventDefault(); if (!enviando) enviar(); }}>
      {almoxarifado && (
        <Campo label="Equipe *">
          <select required value={equipe} onChange={(e) => { setEquipe(e.target.value); setRascunho({ ...rascunho, funcionarioAutorizadoId: '' }); }}>
            <option value="">Selecione a equipe…</option>
            {(setores.dados ?? []).map((s) => <option key={s} value={s}>{s}</option>)}
          </select>
        </Campo>
      )}
      <Campo label="Colaborador que vai receber *">
        <select required value={rascunho.funcionarioAutorizadoId} disabled={almoxarifado && !equipe}
          onChange={(e) => setRascunho({ ...rascunho, funcionarioAutorizadoId: e.target.value === '' ? '' : Number(e.target.value) })}>
          <option value="">{colaboradores.carregando ? 'Carregando…' : almoxarifado && !equipe ? 'Escolha a equipe primeiro' : 'Selecione o colaborador…'}</option>
          {lista.map((f) => <option key={f.id} value={f.id}>{f.nome} · {f.cargo} · mat. {f.matricula}</option>)}
        </select>
      </Campo>
      <fieldset className="campo sol-tipo">
        <legend className="campo__rotulo">Tipo de pedido</legend>
        <div className="sol-tipo__opcoes">
          {(['TROCA', 'ENTREGA'] as TipoRequisicao[]).map((t) => (
            <label key={t} className={`btn btn--chip ${tipo === t ? 'ativo' : ''}`}>
              <input type="radio" name={`tipo-${almoxarifado ? 'a' : 'e'}`} value={t} checked={tipo === t} onChange={() => setTipo(t)} className="sr-only" />
              {t === 'TROCA' ? 'Troca / substituição' : 'Primeira entrega'}
            </label>
          ))}
        </div>
      </fieldset>
      {semEquipe && (
        <div className="alerta alerta--ca inteiro">
          Nenhum colaborador ativo vinculado à sua equipe. Peça ao almoxarifado para ajustar o setor dos colaboradores.
        </div>
      )}
      {almoxarifado && equipe && !colaboradores.carregando && !lista.length && (
        <div className="alerta alerta--ca inteiro">
          Nenhum colaborador ativo nesta equipe. Ajuste o campo <strong>Setor / equipe</strong> em Funcionários.
        </div>
      )}

      <div className="inteiro secao-form">
        <h3 className="secao-form__titulo">Materiais do almoxarifado</h3>
        <EditorItens valor={rascunho} onChange={setRascunho} epis={epis.dados ?? []} funcionarios={[]} semLimite={!almoxarifado} semCabecalho />
      </div>

      <div className="inteiro">
        <FotosUpload valor={fotos} onChange={setFotos} onErro={(m) => avisar(m, true)} obrigatoria={tipo === 'TROCA'} />
      </div>

      <Campo label="Observações para o almoxarifado" inteiro>
        <input value={rascunho.observacoes} maxLength={255} placeholder="Ex.: luva rasgada na palma, tamanho G"
          onChange={(e) => setRascunho({ ...rascunho, observacoes: e.target.value })} />
      </Campo>
      <div className="inteiro" style={{ display: 'flex', justifyContent: 'flex-end' }}>
        <button type="submit" className="btn btn--primario" disabled={enviando || semEquipe}>
          <Send size={16} /> {enviando ? 'Enviando…' : almoxarifado ? 'Requisitar e reservar' : 'Enviar solicitação'}
        </button>
      </div>
    </form>
  );
}

// ===================================================================== encarregado
function VisaoEncarregado() {
  const { usuario } = useAuth();
  const avisar = useToast();
  const minhas = useCarregar(() => requisicaoApi.listar({ equipe: true }), []);
  const [cancelando, setCancelando] = useState<number | null>(null);

  async function cancelar(r: Requisicao) {
    try {
      await requisicaoApi.cancelar(r.id, 'Cancelada pelo encarregado');
      avisar(`Solicitação #${r.id} cancelada.`);
      setCancelando(null);
      minhas.recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    }
  }

  const lista = minhas.dados ?? [];

  return (
    <>
      <div className="cabecalho-pagina">
        <div>
          <h2 style={{ margin: 0 }}>Solicitações de EPI</h2>
          <p><Users size={14} style={{ verticalAlign: '-2px' }} /> {usuario?.setor ?? 'Equipe não vinculada'}</p>
        </div>
      </div>

      <Card titulo="Nova solicitação" subtitulo="O almoxarifado confere o pedido e as fotos antes de liberar a retirada.">
        <FormSolicitacao onEnviada={minhas.recarregar} />
      </Card>

      <Card titulo="Solicitações da equipe" subtitulo="Status atualizado pelo almoxarifado">
        {minhas.carregando && !lista.length && <div className="vazio">Carregando…</div>}
        {!minhas.carregando && !lista.length && <div className="vazio">Nenhuma solicitação ainda.</div>}
        <div className="lista-req">
          {lista.map((r) => (
            <CartaoSolicitacao key={r.id} r={r} acoes={r.status === 'SOLICITADA' && (cancelando === r.id ? (
              <>
                <button type="button" className="btn" onClick={() => setCancelando(null)}>Voltar</button>
                <button type="button" className="btn btn--perigo" onClick={() => cancelar(r)}>Confirmar cancelamento</button>
              </>
            ) : (
              <button type="button" className="btn" style={{ color: 'var(--danger)' }} onClick={() => setCancelando(r.id)}>
                <X size={15} /> Cancelar
              </button>
            ))} />
          ))}
        </div>
      </Card>
    </>
  );
}

// ===================================================================== almoxarifado / gestão
interface LinhaEquipe {
  id: number; equipe: string; solicitacoes: number; trocas: number; pendentes: number; retiradas: number; unidades: number; valor: number;
}

function VisaoAlmoxarifado() {
  const { podeReservar, podeRetirar, podeEditar } = useAuth();
  const avisar = useToast();
  const navigate = useNavigate();
  const [novaAberta, setNovaAberta] = useState(false);
  const [setor, setSetor] = useState('');
  const [status, setStatus] = useState<StatusRequisicao | ''>('');
  const [inicio, setInicio] = useState(inicioDoMes);
  const [fim, setFim] = useState(hojeISO);
  const [rejeitando, setRejeitando] = useState<{ id: number; motivo: string } | null>(null);
  const [ocupado, setOcupado] = useState(false);

  const setores = useCarregar(() => requisicaoApi.setores(), []);
  const lista = useCarregar(() => requisicaoApi.listar({ equipe: true, setor, status, inicio, fim }), [setor, status, inicio, fim]);
  const reqs = lista.dados ?? [];

  // resumo por equipe no período: base para justificar meses com mais saídas/trocas
  const porEquipe = useMemo<LinhaEquipe[]>(() => {
    const m = new Map<string, LinhaEquipe>();
    reqs.forEach((r) => {
      const k = r.setor ?? '—';
      const l = m.get(k) ?? { id: m.size + 1, equipe: k, solicitacoes: 0, trocas: 0, pendentes: 0, retiradas: 0, unidades: 0, valor: 0 };
      l.solicitacoes++;
      if (r.tipo === 'TROCA') l.trocas++;
      if (r.status === 'SOLICITADA' || r.status === 'AGUARDANDO_RETIRADA') l.pendentes++;
      if (r.status === 'RETIRADO') {
        l.retiradas++;
        l.unidades += r.itens.reduce((s, i) => s + i.quantidade, 0);
        l.valor += Number(r.valorTotal ?? 0);
      }
      m.set(k, l);
    });
    return [...m.values()].sort((a, b) => b.valor - a.valor);
  }, [reqs]);

  async function executar(fn: () => Promise<unknown>, ok: string) {
    setOcupado(true);
    try {
      await fn();
      avisar(ok);
      setRejeitando(null);
      lista.recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setOcupado(false);
    }
  }

  function exportar() {
    exportarXlsx(`solicitacoes-equipes-${inicio}-a-${fim}`, reqs.flatMap((r) => r.itens.map((i) => ({
      'Solicitação': r.id, 'Equipe': r.setor, 'Encarregado (aberta por)': r.criadoPor, 'Aberta em': dataHora(r.criadoEm),
      'Tipo': TIPO_REQ_LABEL[r.tipo], 'Status': STATUS_REQ_LABEL[r.status], 'Colaborador': r.funcionarioAutorizadoNome,
      'Matrícula': r.funcionarioAutorizadoMatricula, 'Código': i.epiCodigo, 'Item': i.epiDescricao, 'CA': i.epiCa, 'Qtd': i.quantidade,
      'Valor unit.': i.valorUnitario, 'Total': i.valorTotal, 'Fotos': r.anexos.length, 'Retirado em': dataHora(r.retiradoEm),
      'Analisado por': r.analisadoPor, 'Motivo (rejeição/cancelamento)': r.motivoCancelamento, 'Observações': r.observacoes,
    }))), { aba: 'Solicitações' });
  }

  return (
    <>
      <div className="cabecalho-pagina">
        <div>
          <h2 style={{ margin: 0 }}>Solicitações das equipes</h2>
          <p>Pedidos dos encarregados com fotos do EPI: conferência, aprovação e saídas por equipe.</p>
        </div>
        {podeEditar && !novaAberta && (
          <button className="btn btn--primario" onClick={() => setNovaAberta(true)}>
            <PackagePlus size={16} /> Requisitar materiais do almoxarifado
          </button>
        )}
      </div>

      {podeEditar && novaAberta && (
        <Card titulo="Requisitar materiais do almoxarifado"
          subtitulo="Para um colaborador de uma equipe. Os itens ficam reservados e são baixados na retirada biométrica."
          acoes={<button className="btn btn--icone btn--fantasma" aria-label="Fechar" onClick={() => setNovaAberta(false)}><X size={18} /></button>}>
          <FormSolicitacao almoxarifado onEnviada={() => { setNovaAberta(false); lista.recarregar(); setores.recarregar(); }} />
        </Card>
      )}

      <Card semPadding>
        <div className="filtros">
          <Campo label="Equipe">
            <select value={setor} onChange={(e) => setSetor(e.target.value)}>
              <option value="">Todas</option>
              {(setores.dados ?? []).map((s) => <option key={s} value={s}>{s}</option>)}
            </select>
          </Campo>
          <Campo label="Status">
            <select value={status} onChange={(e) => setStatus(e.target.value as StatusRequisicao | '')}>
              <option value="">Todos</option>
              {(Object.keys(STATUS_REQ_LABEL) as StatusRequisicao[]).map((s) => <option key={s} value={s}>{STATUS_REQ_LABEL[s]}</option>)}
            </select>
          </Campo>
          <Campo label="De"><input type="date" value={inicio} max={fim} onChange={(e) => setInicio(e.target.value)} /></Campo>
          <Campo label="Até"><input type="date" value={fim} min={inicio} onChange={(e) => setFim(e.target.value)} /></Campo>
          <button className="btn" style={{ marginLeft: 'auto' }} disabled={!reqs.length} onClick={exportar}>
            <Download size={16} /> Exportar Excel
          </button>
        </div>
        <DataTable porPagina={null} rotuloContador={['equipe', 'equipes']} dados={porEquipe} vazio="Nenhuma solicitação no período." colunas={[
          { chave: 'equipe', titulo: 'Equipe', render: (l) => <strong>{l.equipe}</strong> },
          { chave: 'solicitacoes', titulo: 'Solicitações', numerica: true },
          { chave: 'trocas', titulo: 'Trocas', numerica: true },
          { chave: 'pendentes', titulo: 'Pendentes', numerica: true },
          { chave: 'retiradas', titulo: 'Retiradas', numerica: true },
          { chave: 'unidades', titulo: 'Unidades retiradas', numerica: true },
          { chave: 'valor', titulo: 'Valor retirado', numerica: true, render: (l) => moeda(l.valor) },
        ]} />
      </Card>

      <Card titulo={`Solicitações (${reqs.length})`} subtitulo="Clique na foto para ampliar">
        {lista.carregando && !reqs.length && <div className="vazio">Carregando…</div>}
        {!lista.carregando && !reqs.length && <div className="vazio">Nenhuma solicitação com esses filtros.</div>}
        <div className="lista-req">
          {reqs.map((r) => (
            <CartaoSolicitacao key={r.id} r={r} acoes={rejeitando?.id === r.id ? (
              <div className="req-card__acao" style={{ width: '100%' }}>
                <Campo label="Motivo da rejeição *">
                  <input autoFocus value={rejeitando.motivo} maxLength={255} placeholder="Ex.: EPI ainda em condições de uso"
                    onChange={(e) => setRejeitando({ ...rejeitando, motivo: e.target.value })} />
                </Campo>
                <div className="req-card__botoes">
                  <button type="button" className="btn" onClick={() => setRejeitando(null)}>Voltar</button>
                  <button type="button" className="btn btn--perigo" disabled={ocupado || !rejeitando.motivo.trim()}
                    onClick={() => executar(() => requisicaoApi.rejeitar(r.id, rejeitando.motivo.trim()), `Solicitação #${r.id} rejeitada.`)}>
                    Rejeitar solicitação
                  </button>
                </div>
              </div>
            ) : (
              <>
                {r.status === 'SOLICITADA' && podeReservar && (
                  <>
                    <button type="button" className="btn btn--primario" disabled={ocupado}
                      onClick={() => executar(() => requisicaoApi.aprovar(r.id), `Solicitação #${r.id} aprovada: itens reservados.`)}>
                      <Check size={15} /> Aprovar e reservar
                    </button>
                    <button type="button" className="btn" onClick={() => setRejeitando({ id: r.id, motivo: '' })}>
                      <Ban size={15} /> Rejeitar
                    </button>
                  </>
                )}
                {r.status === 'AGUARDANDO_RETIRADA' && podeRetirar && (
                  <button type="button" className="btn" onClick={() => navigate(`/retirada?req=${r.id}`)}>
                    <PackageCheck size={15} /> Atender retirada
                  </button>
                )}
              </>
            )} />
          ))}
        </div>
      </Card>
    </>
  );
}
