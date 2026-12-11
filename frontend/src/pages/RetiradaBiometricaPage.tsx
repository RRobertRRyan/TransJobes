import { useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { CheckCircle2, ClipboardList, KeyRound, PackageCheck, Printer, RefreshCw, ScanFace, ShieldAlert, XCircle } from 'lucide-react';
import { funcionarioApi, requisicaoApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { useCarregar } from '@/hooks/useCarregar';
import { useAuth } from '@/context/AuthContext';
import { useToast } from '@/components/ui/Toast';
import Card from '@/components/ui/Card';
import KpiCard from '@/components/ui/KpiCard';
import DataTable, { type Coluna } from '@/components/ui/DataTable';
import { Campo, ConfirmDialog, FormModal, Modal } from '@/components/ui/Modal';
import CameraFacial from '@/components/biometria/CameraFacial';
import { codigoVerificacao, imprimirComprovante } from '@/components/requisicao/ComprovanteRetirada';
import {
  METODO_LABEL, STATUS_REQ_BADGE, STATUS_REQ_LABEL, TIPO_REQ_LABEL, origemReq, type CapturaFacial, type LogBiometria, type Requisicao, type ResultadoRetirada,
} from '@/types/requisicao';
import FotosAnexadas from '@/components/requisicao/FotosAnexadas';
import { moeda, numero } from '@/utils/format';

const dataHora = (iso: string | null) => (iso ? new Date(iso).toLocaleString('pt-BR') : '—');
const EVENTO: Record<LogBiometria['evento'], string> = {
  CADASTRO: 'Cadastro facial', REVOGACAO: 'Revogação', RETIRADA_FACIAL: 'Retirada facial', RETIRADA_CONTINGENCIA: 'Contingência',
};

/** Atendimento de requisições de OS no almoxarifado, com validação facial do colaborador. */
export default function RetiradaBiometricaPage() {
  const { podeRetirar: podeEditar } = useAuth();
  const avisar = useToast();
  const [params, setParams] = useSearchParams();
  const [aba, setAba] = useState<'fila' | 'historico'>('fila');
  const [busca, setBusca] = useState('');

  const pendentes = useCarregar(() => requisicaoApi.listar({ status: 'AGUARDANDO_RETIRADA' }), []);
  const historico = useCarregar(() => requisicaoApi.listar(), []);
  const funcs = useCarregar(() => funcionarioApi.listar({ ativo: true }), []);

  const [selId, setSelId] = useState<number | null>(null);
  const [colaboradorId, setColaboradorId] = useState<number | ''>('');
  const [resultado, setResultado] = useState<ResultadoRetirada | null>(null);
  const [validando, setValidando] = useState(false);
  const [tentativa, setTentativa] = useState(0);
  const [contingencia, setContingencia] = useState(false);
  const [cancelar, setCancelar] = useState<Requisicao | null>(null);
  const [auditoria, setAuditoria] = useState<{ r: Requisicao; logs: LogBiometria[] } | null>(null);

  const fila = useMemo(() => {
    const b = busca.trim().toLowerCase();
    return (pendentes.dados ?? []).filter((r) => !b || [r.osNumero, r.osDescricao, r.equipamento, r.setor, r.funcionarioAutorizadoNome,
      ...r.itens.map((i) => i.epiDescricao)].join(' ').toLowerCase().includes(b));
  }, [pendentes.dados, busca]);

  // seleção vinda da OS (?os=ID), da tela de solicitações das equipes (?req=ID) ou a primeira da fila
  useEffect(() => {
    const lista = pendentes.dados ?? [];
    const os = Number(params.get('os'));
    const req = Number(params.get('req'));
    if (os || req) {
      const r = lista.find((x) => (req ? x.id === req : x.ordemServicoId === os));
      if (r) { selecionar(r); setParams({}, { replace: true }); return; }
    }
    if (selId == null && lista.length && !resultado) selecionar(lista[0]);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pendentes.dados]);

  const sel = resultado?.aprovado ? resultado.requisicao : (pendentes.dados ?? []).find((r) => r.id === selId) ?? null;
  const colaborador = (funcs.dados ?? []).find((f) => f.id === colaboradorId);

  function selecionar(r: Requisicao) {
    setSelId(r.id);
    setColaboradorId(r.funcionarioAutorizadoId ?? '');
    setResultado(null);
    setTentativa((t) => t + 1);
  }

  function recarregar() {
    pendentes.recarregar(); historico.recarregar(); funcs.recarregar();
  }

  async function validarRosto(c: CapturaFacial) {
    if (!sel || colaboradorId === '') return;
    setValidando(true);
    try {
      const r = await requisicaoApi.retirarFacial(sel.id, Number(colaboradorId), c);
      setResultado(r);
      if (r.aprovado) { avisar(`Retirada (${origemReq(sel)}) registrada.`); recarregar(); }
    } catch (e) {
      setResultado(null);
      avisar(mensagemErro(e), true);
    } finally {
      setValidando(false);
    }
  }

  function concluirContingencia(r: ResultadoRetirada) {
    setContingencia(false);
    setResultado(r);
    avisar(r.mensagem);
    recarregar();
  }

  async function confirmarCancelamento() {
    if (!cancelar) return;
    try {
      await requisicaoApi.cancelar(cancelar.id);
      avisar(`Requisição #${cancelar.id} cancelada. Reserva liberada.`);
      setSelId(null); setResultado(null);
      recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setCancelar(null);
    }
  }

  async function abrirAuditoria(r: Requisicao) {
    try { setAuditoria({ r, logs: await requisicaoApi.auditoria(r.id) }); } catch (e) { avisar(mensagemErro(e), true); }
  }

  const h = historico.dados ?? [];
  const retiradas = h.filter((r) => r.status === 'RETIRADO');
  const hoje = new Date().toDateString();
  const kpis = {
    aguardando: pendentes.dados?.length ?? 0,
    reservado: (pendentes.dados ?? []).reduce((s, r) => s + (r.valorEstimado ?? 0), 0),
    hoje: retiradas.filter((r) => r.retiradoEm && new Date(r.retiradoEm).toDateString() === hoje).length,
    contingencia: retiradas.filter((r) => r.metodoValidacao === 'CONTINGENCIA').length,
  };

  const colunasHist: Coluna<Requisicao>[] = [
    { chave: 'id', titulo: 'Req.', numerica: true, render: (r) => <strong>#{r.id}</strong> },
    { chave: 'osNumero', titulo: 'OS / equipe', render: (r) => (r.osNumero != null
      ? <span><strong>{r.osNumero}</strong> <span style={{ color: 'var(--muted)' }}>{r.equipamento}</span></span>
      : <span><strong>{r.setor}</strong> <span style={{ color: 'var(--muted)' }}>{TIPO_REQ_LABEL[r.tipo]}</span></span>) },
    { chave: 'status', titulo: 'Status', render: (r) => (
      <span className={`badge ${STATUS_REQ_BADGE[r.status]}`}>{STATUS_REQ_LABEL[r.status]}</span>) },
    { chave: 'retiradoPorNome', titulo: 'Retirado por', render: (r) => r.retiradoPorNome ?? '—' },
    { chave: 'retiradoEm', titulo: 'Data/hora', valor: (r) => r.retiradoEm ?? r.canceladoEm ?? r.criadoEm,
      render: (r) => dataHora(r.retiradoEm ?? r.canceladoEm) },
    { chave: 'metodoValidacao', titulo: 'Validação', render: (r) => (r.metodoValidacao
      ? <span className={`badge ${r.metodoValidacao === 'FACIAL' ? 'badge--ok' : 'badge--alerta'}`}>{METODO_LABEL[r.metodoValidacao]}</span> : '—') },
    { chave: 'scoreBiometrico', titulo: 'Score', numerica: true, render: (r) => (r.scoreBiometrico != null ? Number(r.scoreBiometrico).toFixed(2) : '—') },
    { chave: 'valorTotal', titulo: 'Valor', numerica: true, render: (r) => moeda(r.valorTotal ?? r.valorEstimado) },
  ];

  return (
    <>
      <div className="cabecalho-pagina">
        <div>
          <h2 style={{ margin: 0 }}>Retirada biométrica</h2>
          <p>Atendimento das requisições das ordens de serviço e das equipes, com validação facial do colaborador.</p>
        </div>
        <button className="btn" onClick={recarregar}><RefreshCw size={16} /> Atualizar</button>
      </div>

      <div className="kpis">
        <KpiCard rotulo="Aguardando retirada" valor={numero(kpis.aguardando)} icone={PackageCheck} cor="var(--warn)" />
        <KpiCard rotulo="Valor reservado" valor={moeda(kpis.reservado)} icone={ClipboardList} cor="var(--chart-2)" />
        <KpiCard rotulo="Retiradas hoje" valor={numero(kpis.hoje)} icone={CheckCircle2} />
        <KpiCard rotulo="Por contingência" valor={numero(kpis.contingencia)} icone={ShieldAlert} cor="var(--danger)" rodape="Exceções auditadas" />
      </div>

      <Card semPadding>
        <div className="abas">
          <button className={`aba ${aba === 'fila' ? 'ativa' : ''}`} onClick={() => setAba('fila')}>Atendimento ({kpis.aguardando})</button>
          <button className={`aba ${aba === 'historico' ? 'ativa' : ''}`} onClick={() => setAba('historico')}>Histórico e auditoria</button>
        </div>

        {aba === 'historico' ? (
          <DataTable colunas={colunasHist} dados={h} porPagina={null} rotuloContador={['requisição', 'requisições']} vazio="Nenhuma requisição registrada."
            acoesExtras={(r) => (
              <>
                {r.status === 'RETIRADO' && (
                  <button className="btn" title="Imprimir / salvar PDF do comprovante" aria-label="Imprimir comprovante"
                    onClick={() => imprimirComprovante(r)}><Printer size={15} /></button>
                )}
                {podeEditar && (
                  <button className="btn" title="Trilha de auditoria" aria-label="Trilha de auditoria" onClick={() => abrirAuditoria(r)}>
                    <ClipboardList size={15} />
                  </button>
                )}
              </>)} />
        ) : (
          <div className="card__corpo retirada">
            {/* ---------------- fila */}
            <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
              <Campo label="Buscar requisição">
                <input placeholder="Nº da OS, equipe, item, colaborador…" value={busca} onChange={(e) => setBusca(e.target.value)} />
              </Campo>
              <div className="fila-req" role="listbox" aria-label="Requisições aguardando retirada">
                {fila.map((r) => (
                  <button key={r.id} role="option" aria-selected={r.id === sel?.id}
                    className={`fila-req__item ${r.id === sel?.id && !resultado?.aprovado ? 'ativo' : ''}`} onClick={() => selecionar(r)}>
                    <span className="fila-req__os"><span>{origemReq(r)}</span><span className="badge badge--alerta">#{r.id}</span></span>
                    <span>{r.osDescricao ?? `${TIPO_REQ_LABEL[r.tipo]} de EPI · equipe`}</span>
                    <span className="fila-req__meta">{r.equipamento ?? (r.anexos.length ? `${r.anexos.length} foto(s) anexada(s)` : 'sem fotos')}</span>
                    <span className="fila-req__meta">
                      {r.itens.length} {r.itens.length === 1 ? 'item' : 'itens'} · {moeda(r.valorEstimado)} · {r.funcionarioAutorizadoNome ?? 'qualquer colaborador'}
                    </span>
                  </button>
                ))}
                {!fila.length && <div className="vazio">{pendentes.carregando ? 'Carregando…' : 'Nenhuma requisição aguardando retirada.'}</div>}
              </div>
            </div>

            {/* ---------------- atendimento */}
            <div className="atendimento">
              {!sel && <div className="vazio">Selecione uma requisição para atender.</div>}
              {sel && (
                <>
                  <div className="passos" aria-label="Etapas">
                    <span className="passo feito"><b>1</b> Conferir itens</span>
                    <span className={`passo ${colaboradorId === '' ? 'atual' : 'feito'}`}><b>2</b> Colaborador</span>
                    <span className={`passo ${colaboradorId !== '' && !resultado?.aprovado ? 'atual' : resultado?.aprovado ? 'feito' : ''}`}><b>3</b> Validação facial</span>
                    <span className={`passo ${resultado?.aprovado ? 'feito' : ''}`}><b>4</b> Baixa</span>
                  </div>

                  <div>
                    <h3 style={{ margin: '0 0 2px' }}>{origemReq(sel)} · {sel.osDescricao ?? TIPO_REQ_LABEL[sel.tipo]}</h3>
                    <div className="card__sub">{sel.equipamento ? `${sel.equipamento} · ` : ''}requisitado por {sel.criadoPor ?? '—'} em {dataHora(sel.criadoEm)}
                      {sel.observacoes && <> · <em>{sel.observacoes}</em></>}</div>
                  </div>
                  {sel.anexos.length > 0 && <FotosAnexadas r={sel} />}
                  <DataTable porPagina={null} rotuloContador={['item', 'itens']} dados={sel.itens} colunas={[
                    { chave: 'epiDescricao', titulo: 'Item', render: (i) => <span><strong>{i.epiDescricao}</strong> <span style={{ color: 'var(--muted)' }}>· {i.epiCodigo}</span></span> },
                    { chave: 'epiCa', titulo: 'CA', render: (i) => i.epiCa ?? '—' },
                    { chave: 'quantidade', titulo: 'Qtd', numerica: true, render: (i) => <strong>{i.quantidade}</strong> },
                    { chave: 'valorUnitario', titulo: 'Valor unit.', numerica: true, render: (i) => moeda(i.valorUnitario) },
                    { chave: 'valorTotal', titulo: 'Total', numerica: true, render: (i) => moeda(i.valorTotal) },
                  ]} />

                  {resultado?.aprovado ? (
                    <Comprovante r={resultado} />
                  ) : !podeEditar ? (
                    <div className="alerta alerta--ca">Seu perfil não pode registrar retiradas (exclusivo do almoxarifado).</div>
                  ) : (
                    <>
                      <Campo label="Colaborador que está retirando">
                        <select value={colaboradorId} disabled={!!sel.funcionarioAutorizadoId}
                          onChange={(e) => { setColaboradorId(e.target.value === '' ? '' : Number(e.target.value)); setResultado(null); }}>
                          <option value="">Selecione o colaborador…</option>
                          {(funcs.dados ?? []).map((f) => (
                            <option key={f.id} value={f.id}>{f.nome} · mat. {f.matricula}{f.biometriaCadastrada ? '' : ' — sem biometria'}</option>
                          ))}
                        </select>
                      </Campo>
                      {sel.funcionarioAutorizadoId && <div className="card__sub">Requisição nominal: somente {sel.funcionarioAutorizadoNome} pode retirar.</div>}

                      {colaborador && !colaborador.biometriaCadastrada && (
                        <div className="alerta alerta--ca">
                          {colaborador.nome} não tem biometria facial cadastrada. Cadastre em Funcionários ou use a contingência.
                        </div>
                      )}

                      {resultado && !resultado.aprovado && (
                        <div className="resultado resultado--falha" role="alert">
                          <XCircle size={40} color="var(--danger)" />
                          <h3>{resultado.mensagem}</h3>
                          {resultado.score != null && (
                            <>
                              <div className="medidor-score"><span style={{ width: `${Math.round(resultado.score * 100)}%` }} /></div>
                              <span className="resultado__score">Similaridade {Number(resultado.score).toFixed(2)} (mínimo 0,50)</span>
                            </>
                          )}
                          <span className="resultado__score">
                            {resultado.tentativasRestantes ? `${resultado.tentativasRestantes} tentativa(s) restante(s) antes de exigir contingência.` : 'Limite de tentativas atingido: use a contingência.'}
                          </span>
                        </div>
                      )}

                      {colaborador?.biometriaCadastrada && (!resultado || (resultado.tentativasRestantes ?? 0) > 0) && (
                        validando ? <div className="vazio">Validando identidade no servidor…</div> : (
                          <CameraFacial key={`${sel.id}-${colaboradorId}-${tentativa}`} amostras={3}
                            rotuloIniciar={resultado ? 'Tentar novamente' : 'Validar rosto do colaborador'}
                            onConcluir={validarRosto} />
                        )
                      )}

                      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', justifyContent: 'center' }}>
                        <button className="btn" disabled={colaboradorId === ''} onClick={() => setContingencia(true)}>
                          <KeyRound size={16} /> Contingência (PIN + supervisor)
                        </button>
                        <button className="btn" style={{ color: 'var(--danger)' }} onClick={() => setCancelar(sel)}>
                          <XCircle size={16} /> Cancelar requisição
                        </button>
                      </div>
                    </>
                  )}
                </>
              )}
            </div>
          </div>
        )}
      </Card>

      {sel && colaborador && (
        <ContingenciaModal aberto={contingencia} requisicao={sel} colaborador={colaborador}
          onFechar={() => setContingencia(false)} onConcluido={concluirContingencia} />
      )}

      <ConfirmDialog titulo="Cancelar requisição" rotuloConfirmar="Cancelar requisição" aberto={!!cancelar}
        onCancelar={() => setCancelar(null)} onConfirmar={confirmarCancelamento}
        mensagem={<>Cancelar a requisição <strong>#{cancelar?.id}</strong> ({cancelar ? origemReq(cancelar) : ''})? Os itens reservados voltam ao saldo disponível.</>} />

      <Modal largo titulo={`Auditoria · requisição #${auditoria?.r.id ?? ''} (${auditoria ? origemReq(auditoria.r) : ''})`} aberto={!!auditoria}
        onFechar={() => setAuditoria(null)}>
        {auditoria && (
          <DataTable porPagina={null} rotuloContador={['evento', 'eventos']} dados={auditoria.logs} vazio="Nenhum evento registrado." colunas={[
            { chave: 'dataHora', titulo: 'Data/hora', render: (l) => dataHora(l.dataHora) },
            { chave: 'evento', titulo: 'Evento', render: (l) => EVENTO[l.evento] },
            { chave: 'sucesso', titulo: 'Resultado', render: (l) => <span className={`badge ${l.sucesso ? 'badge--ok' : 'badge--perigo'}`}>{l.sucesso ? 'Sucesso' : 'Falha'}</span> },
            { chave: 'score', titulo: 'Score', numerica: true, render: (l) => (l.score != null ? Number(l.score).toFixed(2) : '—') },
            { chave: 'motivo', titulo: 'Detalhe', render: (l) => l.motivo ?? '—' },
            { chave: 'ip', titulo: 'IP', render: (l) => l.ip ?? '—' },
          ]} />
        )}
      </Modal>
    </>
  );
}

/** Comprovante exibido após a baixa (pode ser impresso e assinado). */
function Comprovante({ r }: { r: ResultadoRetirada }) {
  const q = r.requisicao;
  const [vias, setVias] = useState(0);
  return (
    <div className="resultado resultado--ok" role="status">
      <CheckCircle2 size={44} color="var(--brand)" />
      <h3>{q.metodoValidacao === 'FACIAL' ? 'Identidade confirmada' : 'Retirada autorizada por contingência'}</h3>
      {q.scoreBiometrico != null && (
        <>
          <div className="medidor-score"><span style={{ width: `${Math.round(Number(q.scoreBiometrico) * 100)}%` }} /></div>
          <span className="resultado__score">Score biométrico {Number(q.scoreBiometrico).toFixed(2)}</span>
        </>
      )}
      <div style={{ fontSize: 13.5, lineHeight: 1.6 }}>
        <strong>{q.retiradoPorNome}</strong> retirou {q.itens.reduce((s, i) => s + i.quantidade, 0)} unidade(s) · {moeda(q.valorTotal)}<br />
        {origemReq(q)} · {dataHora(q.retiradoEm)} · atendido por {q.atendidoPor ?? '—'}
        {q.autorizadoPor && <><br />Autorizado por {q.autorizadoPor}: <em>{q.justificativa}</em></>}<br />
        {q.ordemServicoId != null ? 'Estoque baixado, saída registrada e custo de peças da OS atualizado.' : 'Estoque baixado e saída registrada para a equipe.'}
      </div>
      <span className="resultado__score">Código de verificação {codigoVerificacao(q)}</span>
      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', justifyContent: 'center' }}>
        <button className="btn btn--primario" onClick={() => { imprimirComprovante(q, vias > 0); setVias((v) => v + 1); }}>
          <Printer size={16} /> {vias ? 'Reimprimir comprovante' : 'Imprimir / salvar PDF'}
        </button>
      </div>
      <span className="card__sub">O comprovante pode ser reimpresso a qualquer momento na aba “Histórico e auditoria”.</span>
    </div>
  );
}

/** Fallback auditável: PIN do colaborador + credenciais de supervisor + justificativa. */
function ContingenciaModal({ aberto, requisicao, colaborador, onFechar, onConcluido }: {
  aberto: boolean; requisicao: Requisicao; colaborador: { id: number; nome: string };
  onFechar: () => void; onConcluido: (r: ResultadoRetirada) => void;
}) {
  const [f, setF] = useState({ pin: '', supervisorEmail: '', supervisorSenha: '', justificativa: '' });
  const [erro, setErro] = useState('');
  const [salvando, setSalvando] = useState(false);
  useEffect(() => { if (aberto) { setF({ pin: '', supervisorEmail: '', supervisorSenha: '', justificativa: '' }); setErro(''); } }, [aberto]);

  async function enviar() {
    setSalvando(true); setErro('');
    try {
      onConcluido(await requisicaoApi.retirarContingencia(requisicao.id, { funcionarioId: colaborador.id, ...f }));
    } catch (e) {
      setErro(mensagemErro(e));
    } finally {
      setSalvando(false);
    }
  }

  return (
    <FormModal titulo={`Retirada por contingência · ${origemReq(requisicao)}`} aberto={aberto} salvando={salvando}
      onFechar={onFechar} onSalvar={enviar}>
      <div className="alerta alerta--ca inteiro">
        <ShieldAlert size={18} style={{ flexShrink: 0 }} />
        <span>Use apenas se o reconhecimento facial não for possível. A operação exige o PIN de <strong>{colaborador.nome}</strong>,
          a senha de um supervisor (perfil Administrador) e fica registrada na trilha de auditoria.</span>
      </div>
      <Campo label={`PIN de ${colaborador.nome.split(' ')[0]} *`}>
        <input type="password" inputMode="numeric" autoComplete="off" required minLength={4} maxLength={6} value={f.pin}
          onChange={(e) => setF({ ...f, pin: e.target.value.replace(/\D/g, '') })} />
      </Campo>
      <Campo label="E-mail do supervisor *">
        <input type="email" required autoComplete="off" value={f.supervisorEmail} onChange={(e) => setF({ ...f, supervisorEmail: e.target.value })} />
      </Campo>
      <Campo label="Senha do supervisor *" inteiro>
        <input type="password" required autoComplete="off" value={f.supervisorSenha} onChange={(e) => setF({ ...f, supervisorSenha: e.target.value })} />
      </Campo>
      <Campo label="Justificativa *" inteiro>
        <textarea required minLength={10} maxLength={255} rows={2} placeholder="Ex.: câmera do almoxarifado com defeito; rosto não reconhecido após 5 tentativas"
          value={f.justificativa} onChange={(e) => setF({ ...f, justificativa: e.target.value })} />
      </Campo>
      {erro && <div className="alerta alerta--estoque inteiro" role="alert">{erro}</div>}
      <span className="card__sub inteiro"><ScanFace size={13} /> Score biométrico não é registrado nesta modalidade.</span>
    </FormModal>
  );
}
