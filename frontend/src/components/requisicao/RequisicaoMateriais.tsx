import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Ban, Check, PackageCheck, PackagePlus, Pencil, Plus, Printer, Trash2, X } from 'lucide-react';
import { requisicaoApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { useToast } from '@/components/ui/Toast';
import { Campo } from '@/components/ui/Modal';
import { imprimirComprovante } from './ComprovanteRetirada';
import type { Epi, Funcionario } from '@/types';
import {
  METODO_LABEL, STATUS_REQ_BADGE, STATUS_REQ_LABEL, reqEditavel, type NovaRequisicao, type Requisicao,
} from '@/types/requisicao';
import { moeda } from '@/utils/format';

// ===================================================================== rascunho de itens
export interface LinhaReq { chave: number; epiId: number | ''; quantidade: number }
export interface RascunhoReq { linhas: LinhaReq[]; funcionarioAutorizadoId: number | ''; observacoes: string }

export const rascunhoVazio = (): RascunhoReq => ({ linhas: [], funcionarioAutorizadoId: '', observacoes: '' });
let seq = 0;
export const novaLinha = (epiId: number | '' = '', quantidade = 1): LinhaReq => ({ chave: ++seq, epiId, quantidade });

const rascunhoDe = (r: Requisicao): RascunhoReq => ({
  linhas: r.itens.map((i) => novaLinha(i.epiId, i.quantidade)),
  funcionarioAutorizadoId: r.funcionarioAutorizadoId ?? '',
  observacoes: r.observacoes ?? '',
});

/** Converte o rascunho em payload. Linhas sem item são ignoradas; null = nada a requisitar. */
export function paraPayload(r: RascunhoReq): NovaRequisicao | null {
  const itens = r.linhas.filter((l) => l.epiId !== '' && l.quantidade > 0)
    .map((l) => ({ epiId: Number(l.epiId), quantidade: l.quantidade }));
  return itens.length ? {
    itens, funcionarioAutorizadoId: r.funcionarioAutorizadoId === '' ? null : Number(r.funcionarioAutorizadoId),
    observacoes: r.observacoes.trim() || undefined,
  } : null;
}

/**
 * Problemas que impedem salvar (vazio = ok). Linhas sem item escolhido NÃO bloqueiam (são descartadas).
 * @param folga   unidades que esta mesma requisição já reserva (edição): somam ao disponível
 * @param exigirSaldo false para solicitação sujeita a aprovação (o saldo é conferido na aprovação)
 */
export function validarRascunho(r: RascunhoReq, epis: Epi[], folga = new Map<number, number>(), exigirSaldo = true): string {
  const soma = new Map<number, number>();
  for (const l of r.linhas) {
    if (l.epiId === '') continue;
    if (!l.quantidade || l.quantidade < 1 || !Number.isInteger(l.quantidade)) return 'Informe quantidades inteiras maiores que zero.';
    soma.set(Number(l.epiId), (soma.get(Number(l.epiId)) ?? 0) + l.quantidade);
  }
  if (!exigirSaldo) return '';
  for (const [id, q] of soma) {
    const e = epis.find((x) => x.id === id);
    const disp = (e?.saldoDisponivel ?? 0) + (folga.get(id) ?? 0);
    if (e && q > disp) return `"${e.descricao}": disponível ${disp}, solicitado ${q}.`;
  }
  return '';
}

const totalRascunho = (r: RascunhoReq, epis: Epi[]) => r.linhas.reduce((s, l) => {
  const e = epis.find((x) => x.id === l.epiId);
  return s + (e ? e.valorUnitario * (l.quantidade || 0) : 0);
}, 0);

// ===================================================================== editor de itens (linhas + colaborador)
interface EditorProps {
  valor: RascunhoReq;
  onChange: (r: RascunhoReq) => void;
  epis: Epi[];
  funcionarios: Funcionario[];
  folga?: Map<number, number>;
  /** Solicitação sujeita a aprovação: mostra o saldo, mas não limita a quantidade. */
  semLimite?: boolean;
}

export function EditorItens({ valor, onChange, epis, funcionarios, folga, semLimite }: EditorProps) {
  const setLinha = (chave: number, p: Partial<LinhaReq>) =>
    onChange({ ...valor, linhas: valor.linhas.map((l) => (l.chave === chave ? { ...l, ...p } : l)) });
  const total = useMemo(() => totalRascunho(valor, epis), [valor, epis]);
  const comBio = funcionarios.filter((f) => f.biometriaCadastrada).length;
  const disp = (e: Epi) => e.saldoDisponivel + (folga?.get(e.id) ?? 0);

  return (
    <div className="editor-itens">
      {valor.linhas.map((l) => {
        const e = epis.find((x) => x.id === l.epiId);
        const excedido = !!e && l.quantidade > disp(e);
        return (
          <div key={l.chave} className="linha-item">
            <Campo label="Item do estoque">
              <select value={l.epiId} onChange={(ev) => setLinha(l.chave, { epiId: ev.target.value === '' ? '' : Number(ev.target.value) })}>
                <option value="">Selecione…</option>
                {epis.map((x) => (
                  <option key={x.id} value={x.id} disabled={!semLimite && disp(x) <= 0 && x.id !== l.epiId}>
                    {x.codigo} · {x.descricao} — disp. {disp(x)} · {moeda(x.valorUnitario)}
                  </option>
                ))}
              </select>
            </Campo>
            <Campo label={e && !semLimite ? `Qtd (máx ${disp(e)})` : 'Qtd'}>
              <input type="number" inputMode="numeric" min={1} max={e && !semLimite ? disp(e) : undefined} value={l.quantidade}
                aria-invalid={excedido} onChange={(ev) => setLinha(l.chave, { quantidade: Number(ev.target.value) })} />
            </Campo>
            <button type="button" className="btn btn--icone" aria-label="Remover item" title="Remover item"
              onClick={() => onChange({ ...valor, linhas: valor.linhas.filter((x) => x.chave !== l.chave) })}>
              <Trash2 size={16} />
            </button>
            {e && (
              <div className={`linha-item__info ${excedido ? 'linha-item__info--erro' : ''}`}>
                {l.quantidade || 0} × {moeda(e.valorUnitario)} = <strong>{moeda(e.valorUnitario * (l.quantidade || 0))}</strong>
                {excedido && (semLimite ? ' · acima do saldo atual: depende de compra/reposição' : ` · disponível só ${disp(e)}`)}
              </div>
            )}
          </div>
        );
      })}
      <button type="button" className="btn" style={{ alignSelf: 'flex-start' }}
        onClick={() => onChange({ ...valor, linhas: [...valor.linhas, novaLinha()] })}>
        <Plus size={16} /> Adicionar item
      </button>

      {valor.linhas.length > 0 && (
        <div className="form-grade">
          <Campo label="Colaborador autorizado a retirar">
            <select value={valor.funcionarioAutorizadoId}
              onChange={(ev) => onChange({ ...valor, funcionarioAutorizadoId: ev.target.value === '' ? '' : Number(ev.target.value) })}>
              <option value="">Qualquer colaborador com biometria ({comBio})</option>
              {funcionarios.map((f) => (
                <option key={f.id} value={f.id}>{f.nome} · {f.cargo}{f.biometriaCadastrada ? '' : ' (sem biometria)'}</option>
              ))}
            </select>
          </Campo>
          <Campo label="Valor estimado">
            <input disabled value={moeda(total)} />
          </Campo>
          <Campo label="Observações para o almoxarifado" inteiro>
            <input value={valor.observacoes} maxLength={255} onChange={(ev) => onChange({ ...valor, observacoes: ev.target.value })} />
          </Campo>
        </div>
      )}
    </div>
  );
}

// ===================================================================== abertura da OS (rascunho opcional)
interface RascunhoProps {
  valor: RascunhoReq;
  onChange: (r: RascunhoReq) => void;
  epis: Epi[];
  funcionarios: Funcionario[];
  podeReservar: boolean;
  bloqueada: boolean;
}

/** Seção opcional do modal "Abrir OS": a OS pode ser aberta sem peças (ex.: corretiva aguardando diagnóstico). */
export function RascunhoRequisicao({ valor, onChange, epis, funcionarios, podeReservar, bloqueada }: RascunhoProps) {
  const aberto = valor.linhas.length > 0;
  return (
    <div className="inteiro secao-form">
      <div className="secao-form__cab">
        <h3 className="secao-form__titulo"><PackagePlus size={18} /> Materiais / peças <span className="badge badge--neutro">opcional</span></h3>
        {aberto && (
          <button type="button" className="btn btn--chip" onClick={() => onChange(rascunhoVazio())}><X size={14} /> Sem materiais agora</button>
        )}
      </div>
      {bloqueada ? (
        <div className="alerta alerta--ca">OS concluída ou cancelada não recebe requisições.</div>
      ) : !aberto ? (
        <>
          <p className="secao-form__sub">
            Pode abrir a OS sem peças (por exemplo, aguardando diagnóstico) e requisitar depois, em <strong>Materiais</strong> na lista de OS.
          </p>
          <button type="button" className="btn" style={{ alignSelf: 'flex-start' }}
            onClick={() => onChange({ ...valor, linhas: [novaLinha()] })}>
            <Plus size={16} /> Requisitar materiais / peças
          </button>
        </>
      ) : (
        <>
          <p className="secao-form__sub">
            {podeReservar
              ? <>Ao salvar, os itens ficam <strong>reservados</strong> no estoque e são baixados na retirada com biometria facial.</>
              : <>Seu pedido será <strong>analisado pela manutenção/almoxarifado</strong>. Nada é reservado até a aprovação.</>}
          </p>
          <EditorItens valor={valor} onChange={onChange} epis={epis} funcionarios={funcionarios} semLimite={!podeReservar} />
        </>
      )}
    </div>
  );
}

// ===================================================================== resumo do custo de peças
export function ResumoCustoPecas({ externo, baixado, reservado }: { externo: number; baixado: number; reservado: number }) {
  return (
    <div className="inteiro resumo-custo" aria-label="Composição do custo de peças">
      <div><span>Almoxarifado (baixado)</span><strong>{moeda(baixado)}</strong><small>automático, na retirada</small></div>
      <div className="resumo-custo__op">+</div>
      <div><span>Compras externas</span><strong>{moeda(externo)}</strong><small>informado na OS</small></div>
      <div className="resumo-custo__op">=</div>
      <div className="resumo-custo__total"><span>Custo de peças</span><strong>{moeda(baixado + externo)}</strong><small>custo real</small></div>
      <div className="resumo-custo__estimado"><span>Reservado / solicitado</span><strong>{moeda(reservado)}</strong><small>estimativa, ainda não é custo</small></div>
    </div>
  );
}

// ===================================================================== gestão dos materiais de uma OS existente
interface MateriaisProps {
  ordem: { id: number; numero: number; aberta: boolean };
  epis: Epi[];
  funcionarios: Funcionario[];
  podeReservar: boolean;
  podeRetirar: boolean;
  /** Chamado após qualquer alteração (para atualizar saldo, custos e a lista de OS). */
  onAlterado: (reqs: Requisicao[]) => void;
  /** Recebe a lista sempre que ela é (re)carregada, inclusive na abertura. */
  onLista?: (reqs: Requisicao[]) => void;
}

type Acao = { id: number; tipo: 'cancelar' | 'rejeitar'; motivo: string } | null;

/**
 * Materiais da OS já criada. As ações são aplicadas NA HORA (não dependem de salvar a OS):
 * adicionar requisição, alterar/substituir itens e colaborador, cancelar, aprovar/rejeitar solicitações.
 */
export function MateriaisOS({ ordem, epis, funcionarios, podeReservar, podeRetirar, onAlterado, onLista }: MateriaisProps) {
  const avisar = useToast();
  const navigate = useNavigate();
  const [reqs, setReqs] = useState<Requisicao[] | null>(null);
  const [editando, setEditando] = useState<{ id: number; r: RascunhoReq } | null>(null);
  const [nova, setNova] = useState<RascunhoReq>(rascunhoVazio);
  const [acao, setAcao] = useState<Acao>(null);
  const [ocupado, setOcupado] = useState(false);
  const onListaRef = useRef(onLista);
  onListaRef.current = onLista;

  const carregar = useCallback(async () => {
    try {
      const l = await requisicaoApi.listar({ ordemId: ordem.id });
      setReqs(l);
      onListaRef.current?.(l);
      return l;
    } catch (e) {
      avisar(mensagemErro(e), true);
      return null;
    }
  }, [ordem.id, avisar]);
  useEffect(() => { carregar(); }, [carregar]);

  async function executar(fn: () => Promise<unknown>, ok: string) {
    setOcupado(true);
    try {
      await fn();
      avisar(ok);
      const l = await carregar();
      if (l) onAlterado(l);
      return true;
    } catch (e) {
      avisar(mensagemErro(e), true);
      return false;
    } finally {
      setOcupado(false);
    }
  }

  async function salvarEdicao(r: Requisicao) {
    if (!editando) return;
    const payload = paraPayload(editando.r);
    if (!payload) { avisar('Deixe ao menos um item, ou cancele a requisição.', true); return; }
    const folga = r.status === 'AGUARDANDO_RETIRADA' ? new Map(r.itens.map((i) => [i.epiId, i.quantidade])) : undefined;
    const problema = validarRascunho(editando.r, epis, folga, r.status === 'AGUARDANDO_RETIRADA');
    if (problema) { avisar(problema, true); return; }
    if (await executar(() => requisicaoApi.atualizar(r.id, payload),
      `Requisição #${r.id} atualizada${r.status === 'AGUARDANDO_RETIRADA' ? ': reserva ajustada no estoque' : ''}.`)) setEditando(null);
  }

  async function criarNova() {
    const payload = paraPayload(nova);
    if (!payload) { avisar('Selecione ao menos um item.', true); return; }
    const problema = validarRascunho(nova, epis, undefined, podeReservar);
    if (problema) { avisar(problema, true); return; }
    if (await executar(() => requisicaoApi.criar(ordem.id, payload),
      podeReservar ? 'Itens reservados: aguardando retirada no almoxarifado.' : 'Solicitação enviada para aprovação.')) setNova(rascunhoVazio());
  }

  async function confirmarAcao(r: Requisicao) {
    if (!acao) return;
    if (acao.tipo === 'rejeitar' && !acao.motivo.trim()) { avisar('Informe o motivo da rejeição.', true); return; }
    const ok = acao.tipo === 'cancelar'
      ? await executar(() => requisicaoApi.cancelar(r.id, acao.motivo.trim() || undefined),
        r.status === 'AGUARDANDO_RETIRADA' ? `Requisição #${r.id} cancelada. Reserva liberada.` : `Requisição #${r.id} cancelada.`)
      : await executar(() => requisicaoApi.rejeitar(r.id, acao.motivo.trim()), `Solicitação #${r.id} rejeitada.`);
    if (ok) setAcao(null);
  }

  const lista = reqs ?? [];
  const ativas = lista.filter(reqEditavel);
  const historico = lista.filter((r) => !reqEditavel(r));

  const cartao = (r: Requisicao) => {
    const emEdicao = editando?.id === r.id;
    const folga = r.status === 'AGUARDANDO_RETIRADA' ? new Map(r.itens.map((i) => [i.epiId, i.quantidade])) : undefined;
    return (
      <div key={r.id} className={`req-card req-card--${r.status.toLowerCase()}`}>
        <div className="req-card__topo">
          <strong>Requisição #{r.id}</strong>
          <span className={`badge ${STATUS_REQ_BADGE[r.status]}`}>{STATUS_REQ_LABEL[r.status]}</span>
        </div>

        {emEdicao ? (
          <EditorItens valor={editando.r} onChange={(x) => setEditando({ id: r.id, r: x })} epis={epis} funcionarios={funcionarios}
            folga={folga} semLimite={r.status === 'SOLICITADA'} />
        ) : (
          <ul className="req-card__itens">
            {r.itens.map((i) => (
              <li key={i.id}><strong>{i.quantidade}×</strong> {i.epiDescricao} <span className="req-card__meta">· {i.epiCodigo} · {moeda(i.valorTotal)}</span></li>
            ))}
          </ul>
        )}

        {!emEdicao && (
          <div className="req-card__meta">
            {r.status === 'RETIRADO' ? (
              <>Retirado por <strong>{r.retiradoPorNome}</strong> em {new Date(r.retiradoEm!).toLocaleString('pt-BR')} ·{' '}
                {METODO_LABEL[r.metodoValidacao!]}{r.scoreBiometrico != null ? ` (score ${Number(r.scoreBiometrico).toFixed(2)})` : ''} ·
                {' '}<strong>{moeda(r.valorTotal)}</strong> lançado no custo</>
            ) : (
              <>Retirada por: {r.funcionarioAutorizadoNome ?? 'qualquer colaborador com biometria'} · estimado {moeda(r.valorEstimado)}
                {r.criadoPor && <> · pedido por {r.criadoPor}</>}
                {r.atualizadoPor && <> · alterado por {r.atualizadoPor}</>}
                {r.analisadoPor && r.status === 'AGUARDANDO_RETIRADA' && <> · aprovado por {r.analisadoPor}</>}</>
            )}
            {(r.status === 'CANCELADA' || r.status === 'REJEITADA') && r.motivoCancelamento && <> · motivo: <em>{r.motivoCancelamento}</em></>}
          </div>
        )}
        {r.observacoes && !emEdicao && <div className="req-card__meta">Obs.: {r.observacoes}</div>}

        {acao?.id === r.id ? (
          <div className="req-card__acao">
            <Campo label={acao.tipo === 'rejeitar' ? 'Motivo da rejeição *' : 'Motivo do cancelamento (opcional)'}>
              <input autoFocus value={acao.motivo} maxLength={255} onChange={(e) => setAcao({ ...acao, motivo: e.target.value })}
                onKeyDown={(e) => { if (e.key === 'Enter') { e.preventDefault(); confirmarAcao(r); } }} />
            </Campo>
            <div className="req-card__botoes">
              <button type="button" className="btn" onClick={() => setAcao(null)}>Voltar</button>
              <button type="button" className="btn btn--perigo" disabled={ocupado} onClick={() => confirmarAcao(r)}>
                {acao.tipo === 'rejeitar' ? 'Rejeitar solicitação' : 'Cancelar requisição'}
              </button>
            </div>
          </div>
        ) : emEdicao ? (
          <div className="req-card__botoes">
            <button type="button" className="btn" onClick={() => setEditando(null)}>Descartar</button>
            <button type="button" className="btn btn--primario" disabled={ocupado} onClick={() => salvarEdicao(r)}>
              <Check size={16} /> Salvar itens
            </button>
          </div>
        ) : (
          <div className="req-card__botoes">
            {r.status === 'SOLICITADA' && podeReservar && ordem.aberta && (
              <>
                <button type="button" className="btn btn--primario" disabled={ocupado}
                  onClick={() => executar(() => requisicaoApi.aprovar(r.id), `Solicitação #${r.id} aprovada: itens reservados.`)}>
                  <Check size={15} /> Aprovar e reservar
                </button>
                <button type="button" className="btn" onClick={() => setAcao({ id: r.id, tipo: 'rejeitar', motivo: '' })}>
                  <Ban size={15} /> Rejeitar
                </button>
              </>
            )}
            {reqEditavel(r) && podeReservar && ordem.aberta && (
              <button type="button" className="btn" onClick={() => { setAcao(null); setEditando({ id: r.id, r: rascunhoDe(r) }); }}>
                <Pencil size={15} /> Alterar itens
              </button>
            )}
            {reqEditavel(r) && podeReservar && (
              <button type="button" className="btn" style={{ color: 'var(--danger)' }}
                onClick={() => { setEditando(null); setAcao({ id: r.id, tipo: 'cancelar', motivo: '' }); }}>
                <X size={15} /> Cancelar
              </button>
            )}
            {r.status === 'AGUARDANDO_RETIRADA' && podeRetirar && (
              <button type="button" className="btn" onClick={() => navigate(`/retirada?os=${ordem.id}`)}>
                <PackageCheck size={15} /> Atender retirada
              </button>
            )}
            {r.status === 'RETIRADO' && (
              <button type="button" className="btn" onClick={() => imprimirComprovante(r)}>
                <Printer size={15} /> Comprovante
              </button>
            )}
          </div>
        )}
      </div>
    );
  };

  return (
    <div className="inteiro secao-form">
      <div className="secao-form__cab">
        <h3 className="secao-form__titulo"><PackagePlus size={18} /> Materiais / peças da OS {ordem.numero}</h3>
      </div>
      <p className="secao-form__sub">
        Alterações de materiais são aplicadas <strong>na hora</strong> e refletem no saldo reservado do estoque.
        Itens já retirados no almoxarifado não podem ser alterados.
      </p>

      {reqs == null && <div className="vazio">Carregando…</div>}
      {reqs != null && !lista.length && <div className="req-card__meta">Nenhum material requisitado para esta OS.</div>}
      {ativas.length > 0 && <div className="lista-req">{ativas.map(cartao)}</div>}

      {ordem.aberta ? (
        <div className="req-card req-card--nova">
          <strong>{podeReservar ? 'Reservar mais materiais' : 'Solicitar materiais'}</strong>
          {!podeReservar && <span className="req-card__meta">A solicitação passa pela aprovação da manutenção/almoxarifado antes de reservar.</span>}
          <EditorItens valor={nova} onChange={setNova} epis={epis} funcionarios={funcionarios} semLimite={!podeReservar} />
          {nova.linhas.length > 0 && (
            <div className="req-card__botoes">
              <button type="button" className="btn" onClick={() => setNova(rascunhoVazio())}>Descartar</button>
              <button type="button" className="btn btn--primario" disabled={ocupado} onClick={criarNova}>
                <Check size={16} /> {podeReservar ? 'Reservar itens' : 'Enviar solicitação'}
              </button>
            </div>
          )}
        </div>
      ) : (
        <div className="alerta alerta--ca">OS concluída ou cancelada: não recebe novas requisições.</div>
      )}

      {historico.length > 0 && (
        <details className="req-historico">
          <summary>Retiradas e canceladas ({historico.length})</summary>
          <div className="lista-req">{historico.map(cartao)}</div>
        </details>
      )}
    </div>
  );
}
