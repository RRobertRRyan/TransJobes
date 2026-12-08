/**
 * MODO DEMONSTRAÇÃO – Requisição de materiais da OS e retirada biométrica.
 * Mesmas regras do backend (RequisicaoService, BiometriaService): reserva de estoque, verificação 1:1 por
 * distância euclidiana entre descritores (≤ 0,5), limite de tentativas, contingência por PIN + supervisor e
 * trilha de auditoria. Os descritores ficam só em memória e somem ao recarregar a página.
 *
 * Para testar sem câmera: o colaborador "DEMO_PIN" (primeiro funcionário ativo) já vem com PIN 1234 e um
 * descritor fictício. A retirada facial dele falha ("Rosto não reconhecido") e a contingência funciona com
 * supervisor admin@transjobes.com.br / admin123.
 *
 * Perfis: quem é MANUTENCAO/ALMOXARIFE/ADMIN reserva na hora; o SOLICITANTE gera uma solicitação (SOLICITADA)
 * que só reserva estoque quando aprovada.
 */
import type { MetodoValidacao, StatusRequisicao, TipoRequisicao } from '@/types/requisicao';

export const PIN_DEMO = '1234';

interface EpiRef {
  id: number; codigo: string; descricao: string; ca: string | null; valorUnitario: number; saldoAtual: number;
  saldoReservado: number; ativo: boolean;
}
interface FuncRef { id: number; nome: string; matricula: string; ativo: boolean; setor?: string | null }
interface OrdemRef { id: number; numero: number; descricao: string; status: string; custoPecas: number; veiculoId: number }

interface ItemM { id: number; epiId: number; quantidade: number; valorUnitario: number; movimentacaoId: number | null }
interface AnexoM { id: number; nomeOriginal: string; contentType: string; tamanhoBytes: number; enviadoEm: string; enviadoPor: string; blob: Blob }
interface ReqM {
  /** null = solicitação de equipe (encarregado). */
  id: number; ordemId: number | null; setor: string | null; tipo: TipoRequisicao; anexos: AnexoM[]; status: StatusRequisicao; funcionarioAutorizadoId: number | null; observacoes: string | null;
  criadoPor: string; criadoEm: string; itens: ItemM[];
  retiradoEm: string | null; retiradoPorId: number | null; metodoValidacao: MetodoValidacao | null; scoreBiometrico: number | null;
  atendidoPor: string | null; autorizadoPor: string | null; justificativa: string | null; valorTotal: number | null;
  canceladoEm: string | null; canceladoPor: string | null; motivoCancelamento: string | null;
  analisadoPor: string | null; analisadoEm: string | null; atualizadoPor: string | null; atualizadoEm: string | null;
}
interface BioM {
  funcionarioId: number; descritor: number[]; amostras: number; pin: string | null; consentimentoEm: string;
  consentimentoVersao: string; atualizadoEm: string; modelo: string;
}
type Evento = 'CADASTRO' | 'REVOGACAO' | 'RETIRADA_FACIAL' | 'RETIRADA_CONTINGENCIA';
interface LogM {
  id: number; dataHora: string; evento: Evento; sucesso: boolean; funcionarioId: number | null; requisicaoId: number | null;
  score: number | null; distancia: number | null; motivo: string | null; ip: string | null;
}

export interface CtxReq {
  epi: (id: number) => EpiRef | undefined;
  funcionario: (id: number) => FuncRef | undefined;
  funcionariosAtivos: () => FuncRef[];
  ordem: (id: number) => OrdemRef | undefined;
  equipamento: (veiculoId: number) => string;
  /** Registra a saída ENTREGA vinculada à OS e devolve o id da movimentação. */
  registrarSaida: (m: {
    epiId: number; funcionarioId: number; quantidade: number; valorUnitario: number; observacoes: string;
    ordemServicoId: number | null; osNumero: number | null; requisicaoId: number; metodoValidacao: MetodoValidacao; scoreBiometrico: number | null;
  }) => number;
  /** Usuário logado no modo demo. */
  usuario: () => { nome: string; email: string; perfil: string };
  /** Equipe imposta quando o usuário logado é ENCARREGADO; null para os demais perfis. */
  setorDoUsuario: () => string | null;
  setoresEncarregados: () => string[];
  /** Nome do supervisor (perfil ADMIN) se e-mail/senha conferem. */
  supervisor: (email: string, senha: string) => string | null;
  erro: (status: number, msg: string, campos?: Record<string, string>) => Error;
  hoje: () => string;
}

const DIST_MAX = 0.5;
const SCORE_MIN = 0.6;
const TENTATIVAS = 5;
const JANELA_MS = 15 * 60_000;
const MODELO = 'face-api/resnet34-128d';

// ------------------------------------------------------------------ vetores
const distancia = (a: number[], b: number[]) => Math.sqrt(a.reduce((s, x, i) => s + (x - b[i]) ** 2, 0));
const normalizar = (v: number[]) => { const n = Math.hypot(...v) || 1; return v.map((x) => x / n); };
const media = (l: number[][]) => l[0].map((_, i) => l.reduce((s, v) => s + v[i], 0) / l.length);

export function criarRotasRequisicao(ctx: CtxReq) {
  const regra = (m: string) => ctx.erro(422, m);
  const naoEncontrado = (r: string, id: unknown) => ctx.erro(404, `${r} não encontrado(a): ${id}`);
  const agora = () => new Date().toISOString();
  let seq = 80_000;

  const reqs: ReqM[] = [];
  const bios = new Map<number, BioM>();
  const logs: LogM[] = [];

  const log = (l: Omit<LogM, 'id' | 'dataHora' | 'ip'>) => logs.push({ ...l, id: ++seq, dataHora: agora(), ip: '127.0.0.1' });

  // ---------------- semente: um colaborador com PIN para testar a contingência sem câmera
  const demo = ctx.funcionariosAtivos()[0];
  if (demo) {
    let x = 7; const rnd = () => ((x = (x * 16807) % 2147483647) / 2147483647) - 0.5;
    bios.set(demo.id, {
      funcionarioId: demo.id, descritor: normalizar(Array.from({ length: 128 }, rnd)), amostras: 5, pin: PIN_DEMO,
      consentimentoEm: agora(), consentimentoVersao: 'v1-2026', atualizadoEm: agora(), modelo: `${MODELO} (demo)`,
    });
  }

  // ---------------- respostas
  function reqResp(r: ReqM) {
    const o = r.ordemId != null ? ctx.ordem(r.ordemId) : undefined;
    const valores = ctx.setorDoUsuario() == null; // = Visibilidade do backend: encarregado sem R$
    const fa = r.funcionarioAutorizadoId ? ctx.funcionario(r.funcionarioAutorizadoId) : undefined;
    const itens = r.itens.map((i) => {
      const e = ctx.epi(i.epiId)!;
      const vu = r.status === 'RETIRADO' ? i.valorUnitario : e.valorUnitario;
      return { id: i.id, epiId: e.id, epiCodigo: e.codigo, epiDescricao: e.descricao, epiCa: e.ca, quantidade: i.quantidade,
        saldoAtual: e.saldoAtual, valorUnitario: valores ? vu : null, valorTotal: valores ? vu * i.quantidade : null, movimentacaoId: i.movimentacaoId };
    });
    return {
      id: r.id, ordemServicoId: r.ordemId, osNumero: o?.numero ?? null, osDescricao: o?.descricao ?? null, osStatus: o?.status ?? null,
      equipamento: o ? ctx.equipamento(o.veiculoId) : null, status: r.status,
      funcionarioAutorizadoId: fa?.id ?? null, funcionarioAutorizadoNome: fa?.nome ?? null, funcionarioAutorizadoMatricula: fa?.matricula ?? null,
      observacoes: r.observacoes, criadoPor: r.criadoPor, criadoEm: r.criadoEm, itens,
      valorEstimado: valores ? itens.reduce((s, i) => s + (i.valorTotal ?? 0), 0) : null,
      retiradoEm: r.retiradoEm, retiradoPorId: r.retiradoPorId,
      retiradoPorNome: r.retiradoPorId ? ctx.funcionario(r.retiradoPorId)?.nome ?? null : null,
      metodoValidacao: r.metodoValidacao, scoreBiometrico: valores ? r.scoreBiometrico : null, atendidoPor: r.atendidoPor,
      autorizadoPor: r.autorizadoPor, justificativa: r.justificativa, valorTotal: valores ? r.valorTotal : null, canceladoEm: r.canceladoEm,
      retiradoPorMatricula: r.retiradoPorId ? ctx.funcionario(r.retiradoPorId)?.matricula ?? null : null,
      canceladoPor: r.canceladoPor, motivoCancelamento: r.motivoCancelamento, analisadoPor: r.analisadoPor,
      analisadoEm: r.analisadoEm, atualizadoPor: r.atualizadoPor, atualizadoEm: r.atualizadoEm,
      setor: r.setor, tipo: r.tipo, anexos: r.anexos.map(({ blob: _b, ...a }) => a), // eslint-disable-line @typescript-eslint/no-unused-vars
    };
  }
  function statusBio(funcionarioId: number) {
    const b = bios.get(funcionarioId);
    return b
      ? { cadastrada: true, pinCadastrado: !!b.pin, amostras: b.amostras, modelo: b.modelo, consentimentoEm: b.consentimentoEm,
        consentimentoVersao: b.consentimentoVersao, atualizadoEm: b.atualizadoEm }
      : { cadastrada: false, pinCadastrado: false, amostras: null, modelo: null, consentimentoEm: null, consentimentoVersao: null, atualizadoEm: null };
  }

  // ---------------- reserva de estoque
  const reservar = (r: ReqM, sinal: 1 | -1) => r.itens.forEach((i) => {
    const e = ctx.epi(i.epiId); if (e) e.saldoReservado = Math.max(0, e.saldoReservado + sinal * i.quantidade);
  });
  const editavel = (r: ReqM) => r.status === 'SOLICITADA' || r.status === 'AGUARDANDO_RETIRADA';
  const podeReservar = () => ['ADMIN', 'ALMOXARIFE', 'MANUTENCAO'].includes(ctx.usuario().perfil);
  function cancelar(r: ReqM, motivo?: string | null) {
    if (!editavel(r)) throw regra('Só requisições ainda não retiradas podem ser canceladas');
    if (r.status === 'AGUARDANDO_RETIRADA') reservar(r, -1);
    Object.assign(r, { status: 'CANCELADA', canceladoEm: agora(), canceladoPor: ctx.usuario().nome, motivoCancelamento: motivo?.trim() || null });
  }
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  function somar(itens: any[]) {
    const qtd = new Map<number, number>();
    for (const i of itens ?? []) {
      if (!i.quantidade || i.quantidade < 1) throw ctx.erro(400, 'Dados inválidos', { quantidade: 'deve ser maior que 0' });
      qtd.set(Number(i.epiId), (qtd.get(Number(i.epiId)) ?? 0) + Number(i.quantidade));
    }
    if (!qtd.size) throw ctx.erro(400, 'Dados inválidos', { itens: 'informe ao menos um item' });
    return qtd;
  }
  const disponivel = (e: EpiRef) => e.saldoAtual - e.saldoReservado;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  function cabecalho(r: ReqM, b: any) {
    const fid = b.funcionarioAutorizadoId ? Number(b.funcionarioAutorizadoId) : null;
    if (fid) {
      const f = ctx.funcionario(fid); if (!f) throw naoEncontrado('Funcionário', fid);
      if (!f.ativo) throw regra(`Colaborador ${f.nome} está inativo`);
    }
    r.funcionarioAutorizadoId = fid;
    r.observacoes = b.observacoes?.trim() || null;
  }
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  function atualizar(r: ReqM, b: any) {
    if (!editavel(r))
      throw regra(r.status === 'RETIRADO' ? 'Esta requisição já foi retirada no almoxarifado: os itens não podem mais ser alterados.'
        : 'Esta requisição não pode mais ser alterada.');
    const o = r.ordemId != null ? ctx.ordem(r.ordemId)! : null;
    if (o && !aberta(o)) throw regra(`A OS ${o.numero} não está mais aberta`);
    const novo = somar(b.itens);
    const atual = new Map<number, number>();
    r.itens.forEach((i) => atual.set(i.epiId, (atual.get(i.epiId) ?? 0) + i.quantidade));
    for (const [id, q] of novo) {
      const e = ctx.epi(id); if (!e || (!e.ativo && !atual.has(id))) throw naoEncontrado('EPI', id);
      const delta = q - (atual.get(id) ?? 0);
      if (r.status === 'AGUARDANDO_RETIRADA' && delta > 0 && disponivel(e) < delta)
        throw regra(`Saldo disponível insuficiente de "${e.descricao}": disponível ${disponivel(e)}, acréscimo solicitado ${delta}.`);
    }
    cabecalho(r, b);
    if (r.status === 'AGUARDANDO_RETIRADA') reservar(r, -1);
    r.itens = [...novo].map(([epiId, quantidade]) => {
      const ex = r.itens.find((i) => i.epiId === epiId);
      return ex ? { ...ex, quantidade } : { id: ++seq, epiId, quantidade, valorUnitario: ctx.epi(epiId)!.valorUnitario, movimentacaoId: null };
    });
    if (r.status === 'AGUARDANDO_RETIRADA') reservar(r, 1);
    r.atualizadoPor = ctx.usuario().nome; r.atualizadoEm = agora();
  }
  function aprovar(r: ReqM) {
    if (r.status !== 'SOLICITADA') throw regra('Só solicitações aguardando aprovação podem ser aprovadas');
    const o = r.ordemId != null ? ctx.ordem(r.ordemId)! : null;
    if (o && !aberta(o)) throw regra(`A OS ${o.numero} não está mais aberta`);
    const qtd = new Map<number, number>();
    r.itens.forEach((i) => qtd.set(i.epiId, (qtd.get(i.epiId) ?? 0) + i.quantidade));
    for (const [id, q] of qtd) {
      const e = ctx.epi(id)!;
      if (disponivel(e) < q)
        throw regra(`Saldo disponível insuficiente de "${e.descricao}": disponível ${disponivel(e)} (estoque ${e.saldoAtual}, já reservado ${e.saldoReservado}), solicitado ${q}.`);
    }
    reservar(r, 1);
    Object.assign(r, { status: 'AGUARDANDO_RETIRADA', analisadoPor: ctx.usuario().nome, analisadoEm: agora() });
  }
  function rejeitar(r: ReqM, motivo: string) {
    if (r.status !== 'SOLICITADA') throw regra('Só solicitações aguardando aprovação podem ser rejeitadas');
    if (!motivo?.trim()) throw regra('Informe o motivo da rejeição');
    Object.assign(r, { status: 'REJEITADA', motivoCancelamento: motivo.trim(), analisadoPor: ctx.usuario().nome, analisadoEm: agora() });
  }
  const aberta = (o: OrdemRef) => o.status === 'PENDENTE' || o.status === 'EM_ANDAMENTO';

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  function criar(o: OrdemRef | null, b: any, equipe?: { setor: string; tipo: TipoRequisicao }) {
    if (o && !aberta(o)) throw regra('Só é possível requisitar materiais para OS pendente ou em andamento');
    const reserva = podeReservar();
    const qtd = somar(b.itens);
    for (const [id, q] of qtd) {
      const e = ctx.epi(id); if (!e?.ativo) throw naoEncontrado('EPI', id);
      const disp = disponivel(e);
      if (reserva && q > disp) throw regra(`Saldo disponível insuficiente de "${e.descricao}": disponível ${disp} (estoque ${e.saldoAtual}, já reservado ${e.saldoReservado}), solicitado ${q}.`);
    }
    const r: ReqM = {
      id: ++seq, ordemId: o?.id ?? null, setor: equipe?.setor ?? null, tipo: equipe?.tipo ?? 'ENTREGA', anexos: [], status: reserva ? 'AGUARDANDO_RETIRADA' : 'SOLICITADA', funcionarioAutorizadoId: null, observacoes: null,
      criadoPor: ctx.usuario().nome, criadoEm: agora(),
      itens: [...qtd].map(([epiId, quantidade]) => ({ id: ++seq, epiId, quantidade, valorUnitario: ctx.epi(epiId)!.valorUnitario, movimentacaoId: null })),
      retiradoEm: null, retiradoPorId: null, metodoValidacao: null, scoreBiometrico: null, atendidoPor: null, autorizadoPor: null,
      justificativa: null, valorTotal: null, canceladoEm: null, canceladoPor: null, motivoCancelamento: null,
      analisadoPor: null, analisadoEm: null, atualizadoPor: null, atualizadoEm: null,
    };
    cabecalho(r, b);
    if (reserva) reservar(r, 1);
    reqs.push(r);
    return r;
  }

  // ---------------- retirada
  const obter = (id: number) => { const r = reqs.find((x) => x.id === id); if (!r) throw naoEncontrado('Requisição', id); return r; };
  /** = obterNoEscopo do backend: requisição de outra equipe (ou de OS) responde 404 para o encarregado. */
  const obterNoEscopo = (id: number) => {
    const r = obter(id); const setor = ctx.setorDoUsuario();
    if (setor != null && (r.ordemId != null || r.setor !== setor)) throw naoEncontrado('Requisição', id);
    return r;
  };
  const TIPOS_FOTO = ['image/jpeg', 'image/png', 'image/webp'];
  async function anexar(r: ReqM, fotos: File[]) {
    if (fotos.length > 5) throw regra('Envie no máximo 5 fotos por solicitação');
    for (const f of fotos) {
      if (f.size > 5 * 1024 * 1024) throw regra(`Foto "${f.name}" passa de 5 MB`);
      const cab = new Uint8Array(await f.slice(0, 12).arrayBuffer());
      const tipo = cab[0] === 0xff && cab[1] === 0xd8 ? 'image/jpeg' : cab[0] === 0x89 && cab[1] === 0x50 ? 'image/png'
        : String.fromCharCode(...cab.slice(8, 12)) === 'WEBP' ? 'image/webp' : null;
      if (!tipo || !TIPOS_FOTO.includes(tipo)) throw regra('O arquivo não é uma imagem JPG, PNG ou WEBP válida');
      r.anexos.push({ id: ++seq, nomeOriginal: f.name, contentType: tipo, tamanhoBytes: f.size, enviadoEm: agora(), enviadoPor: ctx.usuario().nome, blob: f });
    }
  }
  function obterPendente(id: number) {
    const r = obter(id);
    if (r.status === 'RETIRADO') throw regra('Esta requisição já foi retirada');
    if (r.status === 'CANCELADA') throw regra('Esta requisição foi cancelada');
    if (r.status === 'REJEITADA') throw regra('Esta solicitação foi rejeitada');
    if (r.status === 'SOLICITADA') throw regra('Esta solicitação ainda aguarda aprovação da manutenção/almoxarifado');
    return r;
  }
  function colaboradorPermitido(r: ReqM, funcionarioId: number) {
    const f = ctx.funcionario(Number(funcionarioId)); if (!f) throw naoEncontrado('Funcionário', funcionarioId);
    if (!f.ativo) throw regra(`Colaborador ${f.nome} está inativo`);
    if (r.funcionarioAutorizadoId && r.funcionarioAutorizadoId !== f.id) {
      const a = ctx.funcionario(r.funcionarioAutorizadoId)!;
      throw regra(`Esta requisição só pode ser retirada por ${a.nome} (matrícula ${a.matricula})`);
    }
    return f;
  }
  const falhasRecentes = (id: number, ev: Evento) =>
    logs.filter((l) => l.requisicaoId === id && l.evento === ev && !l.sucesso && Date.now() - Date.parse(l.dataHora) < JANELA_MS).length;

  function efetivar(r: ReqM, f: FuncRef, metodo: MetodoValidacao, score: number | null, supervisor: string | null, just: string | null) {
    const o = r.ordemId != null ? ctx.ordem(r.ordemId)! : null;
    if (o && !aberta(o)) throw regra(`A OS ${o.numero} não está mais aberta`);
    for (const i of r.itens) {
      const e = ctx.epi(i.epiId)!;
      if (e.saldoAtual < i.quantidade)
        throw regra(`Saldo físico de "${e.descricao}" insuficiente (${e.saldoAtual}) para retirar ${i.quantidade}. Verifique o inventário.`);
    }
    const origem = `${o ? `Retirada OS nº ${o.numero}` : `Solicitação #${r.id}${r.tipo === 'TROCA' ? ' (troca)' : ''} · ${r.setor}`} · ${metodo === 'FACIAL' ? `biometria facial (score ${score?.toFixed(4)})` : `contingência autorizada por ${supervisor}`}`;
    let total = 0;
    for (const i of r.itens) {
      const e = ctx.epi(i.epiId)!;
      e.saldoAtual -= i.quantidade;
      e.saldoReservado = Math.max(0, e.saldoReservado - i.quantidade);
      i.valorUnitario = e.valorUnitario;
      i.movimentacaoId = ctx.registrarSaida({
        epiId: e.id, funcionarioId: f.id, quantidade: i.quantidade, valorUnitario: e.valorUnitario, observacoes: origem,
        ordemServicoId: o?.id ?? null, osNumero: o?.numero ?? null, requisicaoId: r.id, metodoValidacao: metodo, scoreBiometrico: score,
      });
      total += i.quantidade * e.valorUnitario;
    }
    if (o) {
      o.custoPecas = Math.round((o.custoPecas + total) * 100) / 100;
      if (o.status === 'PENDENTE') o.status = 'EM_ANDAMENTO';
    }
    Object.assign(r, {
      status: 'RETIRADO', retiradoEm: agora(), retiradoPorId: f.id, metodoValidacao: metodo, scoreBiometrico: score,
      atendidoPor: ctx.usuario().nome, autorizadoPor: supervisor, justificativa: just, valorTotal: total,
    });
  }

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  function validarAmostras(l: any): number[][] {
    if (!Array.isArray(l) || !l.length) throw regra('Nenhuma amostra facial recebida');
    for (const a of l) if (!Array.isArray(a) || a.length !== 128) throw regra('Descritor facial inválido: esperado 128 valores');
    return l;
  }

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  type H = (m: RegExpMatchArray, p: URLSearchParams, body: any) => unknown;
  const rotas: [string, RegExp, H][] = [
    // ---- biometria
    ['get', /^\/funcionarios\/(\d+)\/biometria$/, (m) => {
      if (!ctx.funcionario(+m[1])) throw naoEncontrado('Funcionário', m[1]);
      return statusBio(+m[1]);
    }],
    ['put', /^\/funcionarios\/(\d+)\/biometria$/, (m, _p, b) => {
      const id = +m[1]; const f = ctx.funcionario(id); if (!f) throw naoEncontrado('Funcionário', id);
      if (!f.ativo) throw regra('Funcionário inativo não pode ter biometria cadastrada');
      if (b?.consentimento !== true) throw ctx.erro(400, 'Dados inválidos', { consentimento: 'o consentimento do colaborador é obrigatório' });
      if (b.pin && !/^\d{4,6}$/.test(b.pin)) throw ctx.erro(400, 'Dados inválidos', { pin: 'PIN deve ter de 4 a 6 dígitos' });
      if (Number(b.scoreDeteccao) < SCORE_MIN)
        throw regra(`Qualidade da captura insuficiente (${Number(b.scoreDeteccao).toFixed(2)}). Melhore a iluminação e centralize o rosto.`);
      const amostras = validarAmostras(b.amostras);
      for (let i = 0; i < amostras.length; i++)
        for (let j = i + 1; j < amostras.length; j++)
          if (distancia(amostras[i], amostras[j]) > DIST_MAX)
            throw regra('As capturas não são consistentes. Mantenha apenas um rosto na câmera e tente de novo.');
      const tpl = normalizar(media(amostras));
      for (const outro of bios.values())
        if (outro.funcionarioId !== id && distancia(tpl, outro.descritor) <= DIST_MAX)
          throw regra(`Este rosto já está cadastrado para outro funcionário (matrícula ${ctx.funcionario(outro.funcionarioId)?.matricula}).`);
      const atual = bios.get(id);
      if (!atual && !b.pin) throw regra('Defina um PIN de 4 a 6 dígitos para a retirada em contingência');
      bios.set(id, {
        funcionarioId: id, descritor: tpl, amostras: amostras.length, pin: b.pin || atual?.pin || null, consentimentoEm: agora(),
        consentimentoVersao: b.versaoTermo, atualizadoEm: agora(), modelo: MODELO,
      });
      log({ evento: 'CADASTRO', sucesso: true, funcionarioId: id, requisicaoId: null, score: Number(b.scoreDeteccao), distancia: null,
        motivo: `${atual ? 'Atualização' : 'Cadastro'} · termo ${b.versaoTermo}` });
      return statusBio(id);
    }],
    ['delete', /^\/funcionarios\/(\d+)\/biometria$/, (m) => { revogar(+m[1], 'Revogação do consentimento'); }],

    // ---- requisições
    ['get', /^\/requisicoes$/, (_m, p) => {
      const st = p.get('status'); const os = p.get('ordemId') ? Number(p.get('ordemId')) : null;
      // encarregado: a equipe é imposta (ignora ?setor da URL), só pedidos de equipe
      const imposto = ctx.setorDoUsuario();
      const setor = imposto ?? p.get('setor'); const equipe = imposto != null ? 'true' : p.get('equipe');
      const ini = p.get('inicio'); const fim = p.get('fim');
      return reqs.filter((r) => (!st || r.status === st) && (!os || r.ordemId === os) && (!setor || r.setor === setor)
        && (!equipe || (equipe === 'true') === (r.ordemId == null))
        && (!ini || r.criadoEm.slice(0, 10) >= ini) && (!fim || r.criadoEm.slice(0, 10) <= fim))
        .sort((a, b) => b.criadoEm.localeCompare(a.criadoEm) || b.id - a.id).map(reqResp);
    }],
    ['get', /^\/requisicoes\/setores$/, () => {
      const s = ctx.setorDoUsuario();
      return s != null ? [s] : [...new Set([...ctx.setoresEncarregados(), ...reqs.map((r) => r.setor).filter(Boolean) as string[]])].sort();
    }],
    ['get', /^\/requisicoes\/(\d+)$/, (m) => reqResp(obterNoEscopo(+m[1]))],
    ['get', /^\/requisicoes\/(\d+)\/anexos\/(\d+)$/, (m) => {
      const a = obterNoEscopo(+m[1]).anexos.find((x) => x.id === +m[2]); if (!a) throw naoEncontrado('Anexo', m[2]);
      return a.blob;
    }],
    ['post', /^\/requisicoes\/solicitacao$/, async (_m, _p, b: FormData) => {
      const dados = JSON.parse(await (b.get('dados') as Blob).text());
      const fotos = b.getAll('fotos') as File[];
      const f = ctx.funcionario(Number(dados.funcionarioId));
      const imposto = ctx.setorDoUsuario();
      if (!f || (imposto != null && f.setor !== imposto)) throw naoEncontrado('Funcionário', dados.funcionarioId);
      if (!f.setor) throw regra(`O colaborador ${f.nome} não está vinculado a uma equipe`);
      if (dados.tipo === 'TROCA' && !fotos.length) throw regra('Para troca/substituição, anexe ao menos uma foto do EPI atual');
      const r = criar(null, { ...dados, funcionarioAutorizadoId: f.id }, { setor: f.setor, tipo: dados.tipo });
      try { await anexar(r, fotos); } catch (e) { cancelar(r); reqs.splice(reqs.indexOf(r), 1); throw e; }
      return reqResp(r);
    }],
    ['get', /^\/requisicoes\/(\d+)\/auditoria$/, (m) => {
      obter(+m[1]);
      return logs.filter((l) => l.requisicaoId === +m[1]).sort((a, b) => b.dataHora.localeCompare(a.dataHora) || b.id - a.id);
    }],
    ['post', /^\/requisicoes\/(\d+)\/cancelar$/, (m, _p, b) => {
      const r = obterNoEscopo(+m[1]);
      if (ctx.setorDoUsuario() != null && r.status !== 'SOLICITADA')
        throw regra('A solicitação já foi analisada pelo almoxarifado: peça o cancelamento a ele');
      cancelar(r, b?.motivo); return reqResp(r);
    }],
    ['post', /^\/requisicoes$/, (_m, _p, b) => {
      const o = ctx.ordem(Number(b?.ordemServicoId)); if (!o) throw naoEncontrado('Ordem de serviço', b?.ordemServicoId);
      return reqResp(criar(o, b));
    }],
    ['put', /^\/requisicoes\/(\d+)$/, (m, _p, b) => { const r = obter(+m[1]); atualizar(r, b); return reqResp(r); }],
    ['post', /^\/requisicoes\/(\d+)\/aprovar$/, (m) => { const r = obter(+m[1]); aprovar(r); return reqResp(r); }],
    ['post', /^\/requisicoes\/(\d+)\/rejeitar$/, (m, _p, b) => { const r = obter(+m[1]); rejeitar(r, b?.motivo); return reqResp(r); }],
    ['post', /^\/requisicoes\/(\d+)\/retirada\/facial$/, (m, _p, b) => {
      const r = obterPendente(+m[1]);
      const f = colaboradorPermitido(r, b?.funcionarioId);
      const restantes = TENTATIVAS - falhasRecentes(r.id, 'RETIRADA_FACIAL');
      if (restantes <= 0)
        throw regra(`Limite de ${TENTATIVAS} tentativas faciais em 15 min atingido para esta requisição. Use a retirada por contingência.`);

      let motivo: string | null = null; let score: number | null = null; let dist: number | null = null;
      if (Number(b.scoreDeteccao) < SCORE_MIN)
        motivo = `Confiança de detecção baixa (${Number(b.scoreDeteccao).toFixed(2)} < ${SCORE_MIN.toFixed(2)}). Ajuste a iluminação e centralize o rosto.`;
      else if (b.vivacidadeAprovada !== true)
        motivo = 'Prova de vida não concluída: movimente levemente a cabeça quando solicitado.';
      else {
        const bio = bios.get(f.id);
        if (!bio) throw regra('Funcionário sem biometria facial cadastrada. Use a contingência ou cadastre em Funcionários.');
        const amostras = validarAmostras(b.amostras);
        const identicas = amostras.some((a, i) => amostras.slice(i + 1).some((c) => distancia(a, c) < 1e-6));
        if (identicas) { motivo = 'Amostras idênticas: captura ao vivo não comprovada'; dist = 1; score = 0; }
        else {
          dist = amostras.reduce((s, a) => s + distancia(normalizar(a), bio.descritor), 0) / amostras.length;
          score = Math.max(0, Math.min(1, 1 - dist));
          if (dist > DIST_MAX) motivo = 'Rosto não reconhecido';
        }
      }
      const score4 = score == null ? null : Math.round(score * 1e4) / 1e4;
      if (motivo) {
        log({ evento: 'RETIRADA_FACIAL', sucesso: false, funcionarioId: f.id, requisicaoId: r.id, score: score ?? Number(b.scoreDeteccao), distancia: dist, motivo });
        return { aprovado: false, mensagem: motivo, score: score4, tentativasRestantes: restantes - 1, requisicao: reqResp(r) };
      }
      efetivar(r, f, 'FACIAL', score4, null, null);
      log({ evento: 'RETIRADA_FACIAL', sucesso: true, funcionarioId: f.id, requisicaoId: r.id, score, distancia: dist,
        motivo: `Retirada aprovada · ${r.ordemId != null ? `OS ${ctx.ordem(r.ordemId)?.numero}` : `equipe ${r.setor}`}` });
      return { aprovado: true, mensagem: 'Identidade confirmada. Retirada registrada.', score: score4, tentativasRestantes: null, requisicao: reqResp(r) };
    }],
    ['post', /^\/requisicoes\/(\d+)\/retirada\/contingencia$/, (m, _p, b) => {
      const r = obterPendente(+m[1]);
      const f = colaboradorPermitido(r, b?.funcionarioId);
      const just = String(b?.justificativa ?? '').trim();
      if (just.length < 10) throw ctx.erro(400, 'Dados inválidos', { justificativa: 'descreva o motivo (mínimo 10 caracteres)' });
      if (falhasRecentes(r.id, 'RETIRADA_CONTINGENCIA') >= TENTATIVAS)
        throw regra('Limite de tentativas de contingência atingido. Aguarde 15 minutos.');
      const bio = bios.get(f.id);
      const supervisor = ctx.supervisor(String(b.supervisorEmail ?? ''), String(b.supervisorSenha ?? ''));
      const motivo = !bio?.pin ? 'Colaborador sem PIN cadastrado. Cadastre a biometria/PIN em Funcionários.'
        : bio.pin !== b.pin ? 'PIN do colaborador incorreto'
          : !supervisor ? 'Autorização negada: e-mail/senha de supervisor (perfil Administrador) inválidos' : null;
      if (motivo) {
        log({ evento: 'RETIRADA_CONTINGENCIA', sucesso: false, funcionarioId: f.id, requisicaoId: r.id, score: null, distancia: null, motivo });
        throw regra(motivo);
      }
      efetivar(r, f, 'CONTINGENCIA', null, supervisor, just);
      log({ evento: 'RETIRADA_CONTINGENCIA', sucesso: true, funcionarioId: f.id, requisicaoId: r.id, score: null, distancia: null,
        motivo: `Autorizado por ${supervisor}: ${just}` });
      return { aprovado: true, mensagem: `Retirada registrada por contingência (autorizada por ${supervisor}).`,
        score: null, tentativasRestantes: null, requisicao: reqResp(r) };
    }],
  ];

  function revogar(funcionarioId: number, motivo: string) {
    if (!ctx.funcionario(funcionarioId)) throw naoEncontrado('Funcionário', funcionarioId);
    if (bios.delete(funcionarioId))
      log({ evento: 'REVOGACAO', sucesso: true, funcionarioId, requisicaoId: null, score: null, distancia: null, motivo });
  }

  return {
    rotas,
    /** Usado pelas rotas de OS e funcionários. */
    ganchos: {
      /** Situação das requisições da OS (contadores e custo estimado ao preço atual). */
      resumo: (ordemId: number) => {
        const minhas = reqs.filter((r) => r.ordemId === ordemId && editavel(r));
        return {
          pendentes: minhas.filter((r) => r.status === 'AGUARDANDO_RETIRADA').length,
          aguardandoAprovacao: minhas.filter((r) => r.status === 'SOLICITADA').length,
          reservado: Math.round(minhas.flatMap((r) => r.itens).reduce((s, i) => s + i.quantidade * (ctx.epi(i.epiId)?.valorUnitario ?? 0), 0) * 100) / 100,
        };
      },
      /** Valor já baixado do almoxarifado para a OS. */
      baixado: (ordemId: number) => reqs.filter((r) => r.ordemId === ordemId && r.status === 'RETIRADO').reduce((s, r) => s + (r.valorTotal ?? 0), 0),
      /** Valida e cria a requisição enviada junto com a OS; cancela as pendentes se a OS foi encerrada. */
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      aoSalvarOrdem: (o: OrdemRef, requisicao: any) => {
        if (requisicao?.itens?.length) criar(o, requisicao);
        if (!aberta(o)) reqs.filter((r) => r.ordemId === o.id && editavel(r)).forEach((r) => cancelar(r, 'OS encerrada'));
      },
      aoExcluirOrdem: (ordemId: number) => {
        const minhas = reqs.filter((r) => r.ordemId === ordemId);
        if (minhas.some((r) => r.status === 'RETIRADO'))
          throw regra(`A OS ${ctx.ordem(ordemId)?.numero} tem materiais retirados (saídas vinculadas). Cancele a OS em vez de excluí-la para preservar a rastreabilidade.`);
        minhas.filter(editavel).forEach((r) => cancelar(r));
        for (const r of minhas) reqs.splice(reqs.indexOf(r), 1);
      },
      biometriaCadastrada: (funcionarioId: number) => bios.get(funcionarioId)?.atualizadoEm ?? null,
      temRequisicao: (funcionarioId: number) => reqs.some((r) => r.funcionarioAutorizadoId === funcionarioId || r.retiradoPorId === funcionarioId),
      revogar: (funcionarioId: number, motivo: string) => revogar(funcionarioId, motivo),
    },
  };
}
