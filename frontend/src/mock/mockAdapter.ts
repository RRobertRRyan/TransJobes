/**
 * MODO DEMONSTRAÇÃO
 * Substitui a API Spring Boot por um "servidor" em memória com os dados da planilha
 * Controle de EPI/Uniforme. Reproduz as mesmas rotas e regras do backend
 * (saldo, estorno, inativação, dashboards). Recarregar a página volta aos dados iniciais.
 *
 * Ativado com:  npm run demo   (usa o arquivo .env.demo -> VITE_DEMO=true)
 */
import { AxiosError, AxiosHeaders, type AxiosResponse, type InternalAxiosRequestConfig } from 'axios';
import dadosIniciais from './dados.json';
import { criarRotasFrota, equipamentoDe, ordemPorId } from './mockFrota';
import { criarRotasRequisicao } from './mockRequisicao';
import { codigoBarrasDoEpi, criarRotasCatalogo } from './mockCatalogo';
import type { ItemRanking, SerieMensal, StatusEstoque, TipoMovimentacao } from '@/types';
import { EQUIPES } from '@/types';
import { agruparPorFuncao } from './funcaoBase';

// ------------------------------------------------------------------ modelo em memória
interface EpiM {
  id: number; codigo: string; descricao: string; categoria: string; ca: string | null; validadeCa: string | null;
  estoqueMinimo: number; estoqueMaximo: number; valorUnitario: number; saldoAtual: number;
  /** Unidades reservadas para requisições de OS aguardando retirada. */
  saldoReservado: number;
  observacoes: string | null; ativo: boolean;
  codigoBarras?: string | null; catalogoId?: number | null;
}
interface FuncM {
  id: number; matricula: string; nome: string; cpf: string | null; cargo: string; setor: string | null;
  dataAdmissao: string | null; ativo: boolean; observacoes: string | null;
}
interface MovM {
  id: number; data: string; tipo: TipoMovimentacao; epiId: number; funcionarioId: number | null; quantidade: number;
  valorUnitario: number; documento: string | null; fornecedor: string | null; observacoes: string | null;
  registradoPor: string | null;
  ordemServicoId?: number | null; osNumero?: number | null; requisicaoId?: number | null;
  metodoValidacao?: 'FACIAL' | 'CONTINGENCIA' | null; scoreBiometrico?: number | null; criadoEm?: string | null;
}
type Dados = { epis: EpiM[]; funcionarios: FuncM[]; movimentacoes: MovM[] };

const db: Dados = JSON.parse(JSON.stringify(dadosIniciais));
db.epis.forEach((e) => { e.saldoReservado ??= 0; });
let seq = 10_000;
/** Usuários do modo demo (um por perfil + os 3 encarregados, cada um com a sua equipe). */
interface UsuarioDemo { id: number; nome: string; email: string; perfil: string; senha: string; setor?: string }
const USUARIOS: UsuarioDemo[] = [
  { id: 1, nome: 'Administrador Transjobes', email: 'admin@transjobes.com.br', perfil: 'ADMIN', senha: 'admin123' },
  { id: 2, nome: 'Almoxarife Transjobes', email: 'almox@transjobes.com.br', perfil: 'ALMOXARIFE', senha: 'almox123' },
  { id: 3, nome: 'Técnico de Manutenção', email: 'manutencao@transjobes.com.br', perfil: 'MANUTENCAO', senha: 'manut123' },
  { id: 4, nome: 'Operador Solicitante', email: 'operador@transjobes.com.br', perfil: 'SOLICITANTE', senha: 'operador123' },
  { id: 5, nome: 'Usuário Consulta', email: 'consulta@transjobes.com.br', perfil: 'CONSULTA', senha: 'consulta123' },
  { id: 6, nome: 'Thiago Castro', email: 'thiago.castro@transjobes.com.br', perfil: 'ENCARREGADO', senha: 'encarregado123', setor: EQUIPES[0] },
  { id: 7, nome: 'Francineuto', email: 'francineuto@transjobes.com.br', perfil: 'ENCARREGADO', senha: 'encarregado123', setor: EQUIPES[1] },
  { id: 8, nome: 'Encarregado Equipe Inocência', email: 'encarregado.inocencia@transjobes.com.br', perfil: 'ENCARREGADO', senha: 'encarregado123', setor: EQUIPES[2] },
];
// demo: distribui alguns colaboradores ativos pelas 3 equipes para os encarregados terem quem atender
db.funcionarios.filter((f) => f.ativo).sort((a, b) => a.nome.localeCompare(b.nome, 'pt-BR')).slice(0, 12)
  .forEach((f, i) => { f.setor = EQUIPES[Math.floor(i / 4)]; });
const ehEncarregado = () => USUARIO.perfil === 'ENCARREGADO';
const semSenha = ({ senha: _s, ...u }: UsuarioDemo) => u; // eslint-disable-line @typescript-eslint/no-unused-vars
let USUARIO: UsuarioDemo = USUARIOS[0];

/** Mesmo RBAC do SecurityConfig do backend. */
function autorizado(metodo: string, url: string, perfil: string) {
  if (metodo === 'put' && url === '/auth/senha') return true;
  // ENCARREGADO: lista fechada (a equipe é filtrada nas rotas e os valores saem nulos)
  if (perfil === 'ENCARREGADO') {
    if (metodo === 'get') return /^\/(auth\/me|epis|funcionarios|requisicoes|requisicoes\/setores|requisicoes\/\d+|requisicoes\/\d+\/anexos\/\d+)$/.test(url);
    return metodo === 'post' && /^\/requisicoes\/(solicitacao|\d+\/cancelar)$/.test(url);
  }
  if (metodo === 'post' && url === '/requisicoes/solicitacao') return ['ADMIN', 'ALMOXARIFE'].includes(perfil);
  // planilhas (modelo, importação, relatórios com R$/CPF): só o almoxarifado, como no backend
  if (url.startsWith('/planilhas')) return ['ADMIN', 'ALMOXARIFE'].includes(perfil);
  if (metodo === 'get') {
    if (/^\/funcionarios\/\d+\/biometria$|^\/requisicoes\/\d+\/auditoria$/.test(url)) return ['ADMIN', 'ALMOXARIFE'].includes(perfil);
    return true;
  }
  if (/^\/requisicoes\/\d+\/retirada\//.test(url)) return ['ADMIN', 'ALMOXARIFE'].includes(perfil);
  if (metodo === 'post' && /^\/(frota\/ordens|requisicoes)$/.test(url)) return perfil !== 'CONSULTA';
  if (/^\/(frota|requisicoes)(\/|$)/.test(url)) return ['ADMIN', 'ALMOXARIFE', 'MANUTENCAO'].includes(perfil);
  return ['ADMIN', 'ALMOXARIFE'].includes(perfil);
}
const SINAL: Record<TipoMovimentacao, number> = { ENTRADA: 1, ENTREGA: -1, DEVOLUCAO: 1, BAIXA: 0 };

class ErroHttp extends Error {
  status: number;
  campos?: Record<string, string>;
  constructor(status: number, mensagem: string, campos?: Record<string, string>) {
    super(mensagem);
    this.status = status;
    this.campos = campos;
  }
}
const regra = (msg: string) => new ErroHttp(422, msg);
const naoEncontrado = (r: string, id: unknown) => new ErroHttp(404, `${r} não encontrado(a): ${id}`);

// ------------------------------------------------------------------ utilitários
const loc = (d: Date) =>
  `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
const hoje = () => loc(new Date());
const somarDias = (iso: string, dias: number) => { const d = new Date(iso + 'T12:00:00'); d.setDate(d.getDate() + dias); return loc(d); };
/** Soma meses como o LocalDate.plusMonths do Java: o dia é limitado ao último dia do mês de destino. */
const somarMeses = (iso: string, meses: number) => {
  const [a, m, d] = iso.split('-').map(Number);
  const alvo = new Date(a, m - 1 + meses, 1);
  const ultimo = new Date(alvo.getFullYear(), alvo.getMonth() + 1, 0).getDate();
  return loc(new Date(alvo.getFullYear(), alvo.getMonth(), Math.min(d, ultimo)));
};
const vazio = (s: unknown) => (s == null || String(s).trim() === '' ? null : String(s).trim());
const total = (m: MovM) => m.quantidade * m.valorUnitario;
const soma = (l: MovM[]) => l.reduce((s, m) => s + total(m), 0);
const qtd = (l: MovM[]) => l.reduce((s, m) => s + m.quantidade, 0);
const epi = (id: number) => db.epis.find((e) => e.id === id);
const func = (id: number | null) => (id == null ? undefined : db.funcionarios.find((f) => f.id === id));

const status = (e: EpiM): StatusEstoque =>
  e.saldoAtual < e.estoqueMinimo ? 'ABAIXO_MINIMO' : e.saldoAtual > e.estoqueMaximo ? 'ACIMA_MAXIMO' : 'OK';
const valorEstoque = (l: EpiM[]) => l.reduce((s, e) => s + Math.max(0, e.saldoAtual) * e.valorUnitario, 0);

const epiResp = (e: EpiM) => {
  const r = {
    ...e, codigoBarras: e.codigoBarras ?? null, catalogoId: e.catalogoId ?? null,
    valorEmEstoque: Math.max(0, e.saldoAtual) * e.valorUnitario as number | null, status: status(e),
    saldoDisponivel: Math.max(0, e.saldoAtual - e.saldoReservado),
    caVencido: !!e.validadeCa && e.validadeCa < hoje(),
  };
  // = EpiDTO do backend: o encarregado não recebe preço, valor em estoque nem observações internas
  return ehEncarregado() ? { ...r, valorUnitario: null, valorEmEstoque: null, observacoes: null } : r;
};
const movResp = (m: MovM) => {
  const e = epi(m.epiId)!;
  const f = func(m.funcionarioId);
  return {
    ...m, epiCodigo: e.codigo, epiDescricao: e.descricao, epiCa: e.ca, categoria: e.categoria,
    funcionarioNome: f?.nome ?? null, funcionarioMatricula: f?.matricula ?? null, valorTotal: total(m),
  };
};
function funcResp(f: FuncM) {
  const l = db.movimentacoes.filter((m) => m.tipo === 'ENTREGA' && m.funcionarioId === f.id);
  const datas = l.map((m) => m.data).sort();
  const bio = req.ganchos.biometriaCadastrada(f.id);
  const enc = ehEncarregado();
  return { ...f, itensRecebidos: qtd(l), custoTotal: enc ? null : soma(l), ultimaRetirada: datas[datas.length - 1] ?? null,
    biometriaCadastrada: !!bio, biometriaAtualizadaEm: bio, observacoes: enc ? null : f.observacoes,
    cpf: enc || USUARIO.perfil === 'CONSULTA' || USUARIO.perfil === 'MANUTENCAO' || USUARIO.perfil === 'SOLICITANTE'
      ? (f.cpf ? `***.***.${f.cpf.replace(/\D/g, '').slice(6, 9)}-${f.cpf.replace(/\D/g, '').slice(9)}` : f.cpf) : f.cpf };
}

// ------------------------------------------------------------------ filtros
interface Filtro {
  inicio?: string; fim?: string; tipos?: TipoMovimentacao[]; epiId?: number; funcionarioId?: number;
  categoria?: string; busca?: string;
}
function lerFiltro(p: URLSearchParams): Filtro {
  const n = (k: string) => (p.get(k) ? Number(p.get(k)) : undefined);
  return {
    inicio: p.get('inicio') || undefined, fim: p.get('fim') || undefined,
    tipos: p.getAll('tipos') as TipoMovimentacao[], epiId: n('epiId'), funcionarioId: n('funcionarioId'),
    categoria: p.get('categoria') || undefined, busca: p.get('busca') || undefined,
  };
}
function filtrar(f: Filtro) {
  const b = f.busca?.toLowerCase();
  return db.movimentacoes
    .filter((m) => (!f.inicio || m.data >= f.inicio) && (!f.fim || m.data <= f.fim)
      && (!f.tipos?.length || f.tipos.includes(m.tipo))
      && (!f.epiId || m.epiId === f.epiId) && (!f.funcionarioId || m.funcionarioId === f.funcionarioId)
      && (!f.categoria || epi(m.epiId)?.categoria === f.categoria)
      && (!b || [epi(m.epiId)?.descricao, func(m.funcionarioId)?.nome, m.documento, m.fornecedor]
        .join(' ').toLowerCase().includes(b)))
    .sort((a, c) => c.data.localeCompare(a.data) || c.id - a.id);
}
const periodo = (f: Filtro) => {
  const fim = f.fim ?? hoje();
  const d = new Date(fim + 'T12:00:00'); d.setDate(1); d.setMonth(d.getMonth() - 11);
  return { inicio: f.inicio ?? loc(d), fim };
};

function serieMensal(l: MovM[], inicio: string, fim: string): SerieMensal[] {
  const out: SerieMensal[] = [];
  let [a, m] = inicio.split('-').map(Number);
  const [fa, fm] = fim.split('-').map(Number);
  while (a < fa || (a === fa && m <= fm)) {
    const k = `${a}-${String(m).padStart(2, '0')}`;
    const lm = l.filter((x) => x.data.startsWith(k));
    const t = (tp: TipoMovimentacao) => lm.filter((x) => x.tipo === tp);
    out.push({ mes: k, entradas: soma(t('ENTRADA')), saidas: soma(t('ENTREGA')), baixas: soma(t('BAIXA')),
      qtdEntradas: qtd(t('ENTRADA')), qtdSaidas: qtd(t('ENTREGA')) });
    if (++m > 12) { m = 1; a++; }
  }
  return out;
}
function ranking(l: MovM[], nome: (m: MovM) => string | null | undefined, id: (m: MovM) => number | null = () => null, lim = 10): ItemRanking[] {
  const g = new Map<string, ItemRanking>();
  l.forEach((m) => {
    const k = nome(m); if (!k) return;
    const it = g.get(k) ?? { id: id(m), nome: k, quantidade: 0, valor: 0 };
    it.quantidade += m.quantidade; it.valor = (it.valor ?? 0) + total(m);
    g.set(k, it);
  });
  return [...g.values()].sort((a, b) => (b.valor ?? 0) - (a.valor ?? 0)).slice(0, lim);
}

// ------------------------------------------------------------------ regras de movimentação (= MovimentacaoService)
function aplicarEfeito(e: EpiM, tipo: TipoMovimentacao, q: number) {
  const novo = e.saldoAtual + SINAL[tipo] * q;
  if (novo < 0) throw regra(`Saldo insuficiente de "${e.descricao}": disponível ${e.saldoAtual}, solicitado ${q}. Gere uma requisição de compra.`);
  // entregas avulsas não podem consumir unidades reservadas para OS
  if (SINAL[tipo] < 0 && novo < e.saldoReservado)
    throw regra(`Saldo disponível insuficiente de "${e.descricao}": ${e.saldoAtual} em estoque, mas ${e.saldoReservado} reservados para ordens de serviço.`);
  e.saldoAtual = novo;
}
/** Saídas geradas por retirada de OS são registros de auditoria: não se editam nem excluem. */
function protegerSaidaDeOs(m: MovM) {
  if (m.requisicaoId)
    throw regra(`Esta saída foi gerada pela retirada da OS nº ${m.osNumero ?? '?'} e não pode ser alterada. Registre uma devolução se necessário.`);
}
function estornarEfeito(e: EpiM, tipo: TipoMovimentacao, q: number) {
  const novo = e.saldoAtual - SINAL[tipo] * q;
  if (novo < 0) throw regra(`Não é possível estornar: o saldo de "${e.descricao}" ficaria negativo (itens já entregues).`);
  e.saldoAtual = novo;
}
// eslint-disable-next-line @typescript-eslint/no-explicit-any
function montarMov(r: any, base?: MovM): MovM {
  const e = epi(Number(r.epiId));
  if (!e || !e.ativo) throw naoEncontrado('EPI', r.epiId);
  const tipo = r.tipo as TipoMovimentacao;
  if (tipo !== 'ENTRADA' && !r.funcionarioId) throw regra(`Informe o funcionário requisitante para ${tipo.toLowerCase()}`);
  if (tipo === 'ENTRADA' && !vazio(r.documento)) throw regra('Informe o número da nota fiscal/pedido da entrada');
  if (!r.quantidade || r.quantidade < 1) throw new ErroHttp(400, 'Dados inválidos', { quantidade: 'deve ser maior que 0' });
  if (r.data > hoje()) throw new ErroHttp(400, 'Dados inválidos', { data: 'não pode ser futura' });
  const f = r.funcionarioId ? func(Number(r.funcionarioId)) : undefined;
  if (r.funcionarioId && !f) throw naoEncontrado('Funcionário', r.funcionarioId);
  if (tipo === 'ENTREGA' && f && !f.ativo) throw regra(`Funcionário ${f.nome} está inativo`);
  const vu = r.valorUnitario != null && r.valorUnitario !== '' ? Number(r.valorUnitario) : e.valorUnitario;
  if (tipo === 'ENTRADA' && r.valorUnitario != null) e.valorUnitario = vu;
  return {
    id: base?.id ?? ++seq, data: r.data, tipo, epiId: e.id, funcionarioId: tipo === 'ENTRADA' ? null : f!.id,
    quantidade: Number(r.quantidade), valorUnitario: vu, documento: vazio(r.documento), fornecedor: vazio(r.fornecedor),
    observacoes: vazio(r.observacoes), registradoPor: base?.registradoPor ?? USUARIO.nome,
  };
}

// ------------------------------------------------------------------ requisições de OS + biometria (src/mock/mockRequisicao.ts)
const req = criarRotasRequisicao({
  epi: (id) => epi(id),
  funcionario: (id) => func(id),
  funcionariosAtivos: () => db.funcionarios.filter((f) => f.ativo).sort((a, b) => a.nome.localeCompare(b.nome, 'pt-BR')),
  ordem: ordemPorId,
  equipamento: equipamentoDe,
  registrarSaida: (s) => {
    const mov: MovM = {
      id: ++seq, data: hoje(), tipo: 'ENTREGA', epiId: s.epiId, funcionarioId: s.funcionarioId, quantidade: s.quantidade,
      valorUnitario: s.valorUnitario, documento: null, fornecedor: null, observacoes: s.observacoes,
      registradoPor: USUARIO.nome, ordemServicoId: s.ordemServicoId, osNumero: s.osNumero, requisicaoId: s.requisicaoId,
      metodoValidacao: s.metodoValidacao, scoreBiometrico: s.scoreBiometrico, criadoEm: new Date().toISOString(),
    };
    db.movimentacoes.push(mov);
    return mov.id;
  },
  usuario: () => USUARIO,
  setorDoUsuario: () => (ehEncarregado() ? USUARIO.setor ?? '(sem equipe)' : null),
  setoresEncarregados: () => USUARIOS.filter((u) => u.setor).map((u) => u.setor!),
  supervisor: (email, senha) => USUARIOS.find((u) => u.perfil === 'ADMIN' && u.email === email.trim().toLowerCase() && u.senha === senha)?.nome ?? null,
  erro: (status, msg, campos) => new ErroHttp(status, msg, campos),
  hoje,
});

// ------------------------------------------------------------------ rotas
// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Handler = (m: RegExpMatchArray, p: URLSearchParams, body: any) => unknown;
// Alertas da Visão Geral (= DashboardService.alertas): severidade → estoque antes de CA → maior déficit / CA mais antigo
const SEVERIDADES = ['CRITICA', 'ALTA', 'MEDIA'];
function alertas(epis: EpiM[]) {
  const h = hoje(); const em30 = somarDias(h, 30); const limite = somarDias(h, 90);
  const itens: { a: Record<string, unknown> & { severidade: string }; tipo: number; chave: number }[] = [];
  for (const e of epis) {
    const base = { referencia: e.codigo, epiId: e.id, descricao: e.descricao, saldo: e.saldoAtual, minimo: e.estoqueMinimo, ca: e.ca, validadeCa: e.validadeCa };
    if (status(e) === 'ABAIXO_MINIMO') {
      const s = e.saldoAtual, m = e.estoqueMinimo;
      const deficit = m ? (m - s) / m : 0;
      itens.push({ tipo: 0, chave: -deficit * 1e6 - (m - s), a: { ...base, tipo: 'ESTOQUE',
        severidade: s <= 0 ? 'CRITICA' : s * 2 < m ? 'ALTA' : 'MEDIA', mensagem: `${e.descricao}: saldo ${s} (mínimo ${m})` } });
    }
    const v = e.validadeCa;
    if (v && v < limite) {
      const vencido = v < h;
      itens.push({ tipo: 1, chave: new Date(v).getTime(), a: { ...base, tipo: 'CA',
        severidade: vencido ? 'CRITICA' : v <= em30 ? 'ALTA' : 'MEDIA',
        mensagem: `CA ${e.ca} de ${e.descricao} ${vencido ? 'vencido em' : 'vence em'} ${v.split('-').reverse().join('/')}` } });
    }
  }
  return itens.sort((x, y) => SEVERIDADES.indexOf(x.a.severidade) - SEVERIDADES.indexOf(y.a.severidade) || x.tipo - y.tipo || x.chave - y.chave)
    .slice(0, 10).map((i) => i.a);
}

const rotas: [string, RegExp, Handler][] = [
  // ---- planilhas: no demo o modelo é gerado no navegador; a importação grava no banco e fica indisponível
  ['get', /^\/planilhas\/(estoque|colaboradores|entradas|veiculos)\/modelo$/, async (m) => {
    const { MODELOS_PLANILHA } = await import('@/types/planilha');
    const { gerarXlsx } = await import('@/utils/xlsx');
    const mod = MODELOS_PLANILHA[m[1] as keyof typeof MODELOS_PLANILHA];
    const cab = mod.flexivel?.cabecalhoModelo ?? [...mod.obrigatorias.map((c) => `${c} *`), ...mod.opcionais];
    return gerarXlsx([Object.fromEntries(cab.map((c) => [c, '']))], { aba: m[1] });
  }],
  ['post', /^\/planilhas\/(analisar|importar)$/, () => {
    throw regra('A conferência e a importação de planilhas usam o banco de dados e não estão disponíveis no modo demonstração.');
  }],
  ['post', /^\/planilhas\/(estoque|colaboradores|entradas)\/validar$/, () => {
    throw regra('A conferência e a importação de planilhas usam o banco de dados e não estão disponíveis no modo demonstração.');
  }],
  ['post', /^\/planilhas\/(estoque|colaboradores|entradas)\/importar$/, () => {
    throw regra('A importação de planilhas grava no banco de dados e não está disponível no modo demonstração.');
  }],
  // Visão Geral (demo): mesmos dados da rota /dashboard/visao-geral; CSV como o servidor, XLSX numa aba só
  ['get', /^\/planilhas\/visao-geral\/exportar$/, async (_m, p) => {
    const rota = rotas.find((r) => r[1].source.includes('visao-geral$') && r[1].source.includes('dashboard'))!;
    const d = rota[2]([] as unknown as RegExpMatchArray, p, null) as import('@/types').DashVisaoGeral;
    const mes = (ym: string) => `${ym.slice(5)}/${ym.slice(0, 4)}`;
    const ant = d.tendenciaAnterior ?? [];
    const sec: unknown[][][] = [
      [['Indicador', 'Valor'], ['Valor em estoque (R$)', d.valorEmEstoque], ['Custo de EPIs entregues (R$)', d.custoSaidasPeriodo],
        ['Variação do custo vs. período anterior (%)', d.variacaoCustoPct], ['Itens entregues', d.itensEntreguesPeriodo],
        ['Funcionários atendidos', d.funcionariosAtendidos], ['EPIs abaixo do mínimo', d.episAbaixoMinimo],
        ['CAs vencidos ou a vencer em 90 dias', d.casVencendo90Dias]],
      [['Mês', 'Saídas (R$)', 'Entradas (R$)', 'Baixas (R$)', 'Mês do período anterior', 'Saídas no período anterior (R$)'],
        ...d.tendencia.map((s, i) => [mes(s.mes), s.saidas, s.entradas, s.baixas, ant[i] ? mes(ant[i].mes) : null, ant[i]?.saidas ?? null])],
      [['Categoria', 'Entregue (R$)', 'Itens'], ...d.custoPorCategoria.map((c) => [c.nome, c.valor, c.quantidade])],
      [['Posição', 'EPI', 'Itens entregues', 'Custo (R$)'], ...d.topEpis.map((t, i) => [i + 1, t.nome, t.quantidade, t.valor])],
      [['Severidade', 'Tipo', 'Código', 'EPI', 'Saldo', 'Mínimo', 'CA', 'Validade do CA'],
        ...d.alertas.map((a) => [a.severidade, a.tipo, a.referencia, a.descricao, a.saldo, a.minimo, a.ca, a.validadeCa])],
    ];
    if (p.get('formato') === 'csv') {
      const cel = (v: unknown) => {
        if (v == null) return '';
        if (typeof v === 'number') return String(Math.round(v * 100) / 100).replace('.', ',');
        const s = /^[=+\-@\t\r\n]/.test(String(v)) ? `'${v}` : String(v); // contra fórmula, como o servidor
        return /[;"\r\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
      };
      const txt = '\uFEFF' + sec.map((t) => t.map((l) => l.map(cel).join(';')).join('\r\n')).join('\r\n\r\n') + '\r\n';
      return new Blob([txt], { type: 'text/csv;charset=utf-8' });
    }
    const { gerarXlsx } = await import('@/utils/xlsx');
    const linhas = sec.flatMap((t, i) => t.slice(1).map((l) => ({
      'Bloco': ['Resumo', 'Tendência', 'Categorias', 'Top EPIs', 'Alertas'][i],
      ...Object.fromEntries(l.map((v, j) => [`Coluna ${j + 1}`, v])),
    })));
    return gerarXlsx(linhas, { aba: 'Visão Geral' });
  }],
  ['get', /^\/planilhas\/encarregados$/, () => USUARIOS.filter((u) => u.perfil === 'ENCARREGADO')
    .map((u) => ({ id: u.id, nome: u.nome, setor: u.setor ?? null }))],
  // ---- autenticação
  ['post', /^\/auth\/login$/, (_m, _p, b) => {
    const u = USUARIOS.find((x) => x.email === String(b?.email ?? '').trim().toLowerCase() && x.senha === b?.senha);
    if (!u) throw new ErroHttp(401, 'E-mail ou senha inválidos');
    USUARIO = u;
    return { token: `demo-${u.id}`, expiraEmMinutos: 480, usuario: semSenha(u) };
  }],
  ['get', /^\/auth\/me$/, () => semSenha(USUARIO)],
  ['put', /^\/auth\/senha$/, (_m, _p, b) => {
    if (b?.senhaAtual !== USUARIO.senha) throw regra('Senha atual incorreta');
    if (String(b?.novaSenha ?? '').length < 10) throw new ErroHttp(400, 'Dados inválidos', { novaSenha: 'a nova senha deve ter de 10 a 72 caracteres' });
    USUARIO.senha = b.novaSenha;
  }],

  // ---- EPIs
  ['get', /^\/epis$/, (_m, p) => {
    const b = p.get('busca')?.toLowerCase(); const c = p.get('categoria'); const s = p.get('status');
    return db.epis.filter((e) => e.ativo && (!c || e.categoria === c) && (!s || status(e) === s)
      && (!b || [e.descricao, e.codigo, e.ca].join(' ').toLowerCase().includes(b) || e.codigoBarras === p.get('busca')?.trim()))
      .sort((a, x) => a.descricao.localeCompare(x.descricao, 'pt-BR')).map(epiResp);
  }],
  ['get', /^\/epis\/(\d+)$/, (m) => { const e = epi(+m[1]); if (!e?.ativo) throw naoEncontrado('EPI', m[1]); return epiResp(e); }],
  ['post', /^\/epis$/, (_m, _p, b) => salvarEpi(b)],
  ['put', /^\/epis\/(\d+)$/, (m, _p, b) => salvarEpi(b, +m[1])],
  ['delete', /^\/epis\/(\d+)$/, (m) => {
    const e = epi(+m[1]); if (!e?.ativo) throw naoEncontrado('EPI', m[1]);
    if (e.saldoReservado > 0)
      throw regra(`O EPI "${e.descricao}" tem ${e.saldoReservado} unidade(s) reservada(s) para ordens de serviço. Cancele as requisições antes de excluir.`);
    e.ativo = false; e.codigoBarras = null;
  }],
  ...criarRotasCatalogo({ regra, naoEncontrado, hoje, epis: () => db.epis }),

  // ---- Funcionários
  ['get', /^\/funcionarios$/, (_m, p) => {
    const b = p.get('busca')?.toLowerCase(); const c = p.get('cargo'); const a = p.get('ativo');
    // = FuncionarioService: o encarregado só vê colaboradores ATIVOS da própria equipe
    const equipe = ehEncarregado() ? USUARIO.setor ?? '(sem equipe)' : null;
    return db.funcionarios.filter((f) => (!a || String(f.ativo) === a) && (!c || f.cargo === c)
      && (!equipe || (f.ativo && f.setor === equipe))
      && (!b || (f.nome + ' ' + f.matricula).toLowerCase().includes(b)))
      .sort((x, y) => x.nome.localeCompare(y.nome, 'pt-BR')).map(funcResp);
  }],
  ['get', /^\/funcionarios\/(\d+)\/ficha$/, (m) => filtrar({ funcionarioId: +m[1] }).map(movResp)],
  ['get', /^\/funcionarios\/(\d+)$/, (m) => { const f = func(+m[1]); if (!f) throw naoEncontrado('Funcionário', m[1]); return funcResp(f); }],
  ['post', /^\/funcionarios$/, (_m, _p, b) => salvarFunc(b)],
  ['put', /^\/funcionarios\/(\d+)$/, (m, _p, b) => salvarFunc(b, +m[1])],
  ['delete', /^\/funcionarios\/(\d+)$/, (m) => {
    const id = +m[1]; const f = func(id); if (!f) throw naoEncontrado('Funcionário', id);
    req.ganchos.revogar(id, 'Desligamento/exclusão do funcionário'); // LGPD: o template não sobrevive ao vínculo
    if (db.movimentacoes.some((x) => x.funcionarioId === id) || req.ganchos.temRequisicao(id)) f.ativo = false;
    else db.funcionarios = db.funcionarios.filter((x) => x.id !== id);
  }],

  // ---- Movimentações
  ['get', /^\/movimentacoes$/, (_m, p) => filtrar(lerFiltro(p)).map(movResp)],
  ['post', /^\/movimentacoes$/, (_m, _p, b) => {
    const mov = montarMov(b);
    aplicarEfeito(epi(mov.epiId)!, mov.tipo, mov.quantidade);
    db.movimentacoes.push(mov);
    return movResp(mov);
  }],
  ['put', /^\/movimentacoes\/(\d+)$/, (m, _p, b) => {
    const atual = db.movimentacoes.find((x) => x.id === +m[1]); if (!atual) throw naoEncontrado('Movimentação', m[1]);
    protegerSaidaDeOs(atual);
    estornarEfeito(epi(atual.epiId)!, atual.tipo, atual.quantidade);
    try {
      const novo = montarMov(b, atual);
      aplicarEfeito(epi(novo.epiId)!, novo.tipo, novo.quantidade);
      Object.assign(atual, novo);
      return movResp(atual);
    } catch (e) {
      aplicarEfeito(epi(atual.epiId)!, atual.tipo, atual.quantidade); // desfaz o estorno (rollback)
      throw e;
    }
  }],
  ['delete', /^\/movimentacoes\/(\d+)$/, (m) => {
    const atual = db.movimentacoes.find((x) => x.id === +m[1]); if (!atual) throw naoEncontrado('Movimentação', m[1]);
    protegerSaidaDeOs(atual);
    estornarEfeito(epi(atual.epiId)!, atual.tipo, atual.quantidade);
    db.movimentacoes = db.movimentacoes.filter((x) => x.id !== atual.id);
  }],

  // ---- Dashboards (= DashboardService)
  ['get', /^\/dashboard\/visao-geral$/, (_m, p) => {
    const f = lerFiltro(p); const { inicio, fim } = periodo(f); const categoria = f.categoria;
    // equipe (setor) = só entregas a funcionários da equipe, sem caixa/acentos (= DashboardService.daEquipe)
    const norm = (s: string) => s.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[^a-z0-9]/g, '');
    const setor = p.get('setor') ? norm(p.get('setor')!) : null;
    const daEquipe = (l: MovM[]) => (!setor ? l : l.filter((m) => {
      const s = m.funcionarioId ? func(m.funcionarioId)?.setor : null;
      return !!s && norm(s) === setor;
    }));
    const movs = daEquipe(filtrar({ inicio, fim, categoria }));
    const entregas = movs.filter((m) => m.tipo === 'ENTREGA');
    const dias = Math.round((new Date(fim).getTime() - new Date(inicio).getTime()) / 864e5) + 1;
    const antIni = somarDias(inicio, -dias), antFim = somarDias(inicio, -1);
    const anterior = soma(daEquipe(filtrar({ inicio: antIni, fim: antFim, tipos: ['ENTREGA'], categoria })));
    const custo = soma(entregas);
    // tendência anterior: mesmos meses deslocados pelo nº de meses do período (= DashboardService)
    const meses = (Number(fim.slice(0, 4)) - Number(inicio.slice(0, 4))) * 12 + Number(fim.slice(5, 7)) - Number(inicio.slice(5, 7)) + 1;
    const a0 = somarMeses(inicio, -meses), a1 = somarMeses(fim, -meses);
    // a rosca não se filtra pela categoria (é ela quem aplica o filtro)
    const entregasRosca = categoria ? daEquipe(filtrar({ inicio, fim, tipos: ['ENTREGA'] })) : entregas;
    const anterioresRosca = daEquipe(filtrar({ inicio: antIni, fim: antFim, tipos: ['ENTREGA'] }));
    const epis = db.epis.filter((e) => e.ativo && (!categoria || e.categoria === categoria));
    const limite = somarDias(hoje(), 90);
    const caAlerta = epis.filter((e) => e.validadeCa && e.validadeCa < limite);
    return {
      valorEmEstoque: valorEstoque(epis),
      custoSaidasPeriodo: custo,
      variacaoCustoPct: anterior ? Math.round(((custo - anterior) / anterior) * 1000) / 10 : null,
      itensEntreguesPeriodo: qtd(entregas),
      episAbaixoMinimo: epis.filter((e) => status(e) === 'ABAIXO_MINIMO').length,
      funcionariosAtendidos: new Set(entregas.map((m) => m.funcionarioId)).size,
      casVencendo90Dias: caAlerta.length,
      tendencia: serieMensal(movs, inicio, fim),
      topEpis: ranking(entregas, (m) => epi(m.epiId)?.descricao, (m) => m.epiId, 5),
      custoPorCategoria: ranking(entregasRosca, (m) => epi(m.epiId)?.categoria),
      alertas: alertas(epis),
      tendenciaAnterior: serieMensal(daEquipe(filtrar({ inicio: a0, fim: a1, categoria })), a0, a1),
      custoPorCategoriaAnterior: ranking(anterioresRosca, (m) => epi(m.epiId)?.categoria, () => null, 1000),
    };
  }],
  ['get', /^\/dashboard\/estoque$/, (_m, p) => {
    const c = p.get('categoria');
    const epis = db.epis.filter((e) => e.ativo && (!c || e.categoria === c));
    const cats = [...new Set(epis.map((e) => e.categoria))];
    return {
      totalItens: epis.length,
      unidadesEmEstoque: epis.reduce((s, e) => s + Math.max(0, e.saldoAtual), 0),
      valorEmEstoque: valorEstoque(epis),
      abaixoMinimo: epis.filter((e) => status(e) === 'ABAIXO_MINIMO').length,
      acimaMaximo: epis.filter((e) => status(e) === 'ACIMA_MAXIMO').length,
      caVencido: epis.filter((e) => e.validadeCa && e.validadeCa < hoje()).length,
      valorPorCategoria: cats.map((k) => {
        const l = epis.filter((e) => e.categoria === k);
        return { id: null, nome: k, quantidade: l.reduce((s, e) => s + Math.max(0, e.saldoAtual), 0), valor: valorEstoque(l) };
      }).sort((a, b) => b.valor - a.valor),
      statusDistribuicao: (['ABAIXO_MINIMO', 'OK', 'ACIMA_MAXIMO'] as StatusEstoque[]).map((s) => ({
        id: null, nome: s, quantidade: epis.filter((e) => status(e) === s).length, valor: null })),
    };
  }],
  ['get', /^\/dashboard\/movimentacoes$/, (_m, p) => {
    const f = lerFiltro(p); const { inicio, fim } = periodo(f);
    const movs = filtrar({ ...f, inicio, fim, busca: undefined });
    const t = soma(movs);
    return {
      registros: movs.length, quantidade: qtd(movs), valorTotal: t, ticketMedio: movs.length ? t / movs.length : 0,
      porMes: serieMensal(movs, inicio, fim),
      porEpi: ranking(movs, (m) => epi(m.epiId)?.descricao, (m) => m.epiId),
      porFuncionario: ranking(movs, (m) => func(m.funcionarioId)?.nome, (m) => m.funcionarioId),
      porTipo: ranking(movs, (m) => m.tipo),
      porFornecedor: ranking(movs, (m) => m.fornecedor),
    };
  }],
  ['get', /^\/dashboard\/funcionarios$/, (_m, p) => {
    const f = lerFiltro(p); const { inicio, fim } = periodo(f); const cargo = p.get('cargo');
    const entregas = filtrar({ inicio, fim, tipos: ['ENTREGA'] }).filter((m) => !cargo || func(m.funcionarioId)?.cargo === cargo);
    const atendidos = new Set(entregas.map((m) => m.funcionarioId)).size;
    return {
      ativos: db.funcionarios.filter((x) => x.ativo).length,
      inativos: db.funcionarios.filter((x) => !x.ativo).length,
      atendidosPeriodo: atendidos,
      custoMedioPorFuncionario: atendidos ? soma(entregas) / atendidos : 0,
      rankingCusto: ranking(entregas, (m) => func(m.funcionarioId)?.nome, (m) => m.funcionarioId),
      custoPorCargo: agruparPorFuncao(entregas, (m) => func(m.funcionarioId)?.cargo)
        .map((g) => ({ id: null, nome: g.nome, quantidade: qtd(g.itens), valor: soma(g.itens) }))
        .sort((a, b) => b.valor - a.valor),
    };
  }],
];

// ---- Gestão de Frotas (src/mock/mockFrota.ts)
rotas.push(...req.rotas, ...criarRotasFrota({
  funcionario: (id) => db.funcionarios.find((f) => f.id === id),
  requisicoes: req.ganchos,
  perfil: () => USUARIO.perfil,
  erro: (status, msg, campos) => new ErroHttp(status, msg, campos),
  hoje,
}));

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function salvarEpi(b: any, id?: number) {
  const atual = id ? epi(id) : undefined;
  if (id && !atual?.ativo) throw naoEncontrado('EPI', id);
  if (!vazio(b.codigo) || !vazio(b.descricao)) throw new ErroHttp(400, 'Dados inválidos', { codigo: 'obrigatório', descricao: 'obrigatório' });
  if (Number(b.estoqueMaximo) < Number(b.estoqueMinimo)) throw regra('Estoque máximo deve ser maior ou igual ao mínimo');
  if (db.epis.some((e) => e.id !== id && e.codigo.toLowerCase() === String(b.codigo).trim().toLowerCase()))
    throw regra(`Já existe um EPI com o código ${b.codigo}`);
  if (db.epis.some((e) => e.id !== id && e.descricao.toLowerCase() === String(b.descricao).trim().toLowerCase()))
    throw regra(`Já existe um EPI com a descrição ${b.descricao}`);
  const ligacao = codigoBarrasDoEpi(b, atual, id ?? 0, db.epis);
  const dados = {
    ...ligacao,
    codigo: String(b.codigo).trim(), descricao: String(b.descricao).trim(), categoria: b.categoria, ca: vazio(b.ca),
    validadeCa: vazio(b.validadeCa), estoqueMinimo: Number(b.estoqueMinimo), estoqueMaximo: Number(b.estoqueMaximo),
    valorUnitario: Number(b.valorUnitario), observacoes: vazio(b.observacoes),
  };
  if (atual) { Object.assign(atual, dados); return epiResp(atual); }
  const novo: EpiM = { id: ++seq, saldoAtual: 0, saldoReservado: 0, ativo: true, ...dados };
  db.epis.push(novo);
  return epiResp(novo);
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function salvarFunc(b: any, id?: number) {
  const atual = id ? func(id) : undefined;
  if (id && !atual) throw naoEncontrado('Funcionário', id);
  if (db.funcionarios.some((f) => f.id !== id && f.matricula === String(b.matricula).trim()))
    throw regra(`Matrícula ${b.matricula} já cadastrada`);
  const cpf = vazio(b.cpf);
  if (cpf && !/^\d{3}\.?\d{3}\.?\d{3}-?\d{2}$/.test(cpf)) throw new ErroHttp(400, 'Dados inválidos', { cpf: 'CPF inválido' });
  if (cpf && db.funcionarios.some((f) => f.id !== id && f.cpf === cpf)) throw regra('CPF já cadastrado para outro funcionário');
  const dados = {
    matricula: String(b.matricula).trim(), nome: String(b.nome).trim(), cpf, cargo: String(b.cargo).trim(),
    setor: vazio(b.setor), dataAdmissao: vazio(b.dataAdmissao), ativo: b.ativo !== false, observacoes: vazio(b.observacoes),
  };
  if (atual) {
    Object.assign(atual, dados);
    if (!atual.ativo) req.ganchos.revogar(atual.id, 'Inativação do funcionário');
    return funcResp(atual);
  }
  const novo: FuncM = { id: ++seq, ...dados };
  db.funcionarios.push(novo);
  return funcResp(novo);
}

// ------------------------------------------------------------------ adaptador axios
const atraso = () => new Promise((r) => setTimeout(r, 120 + Math.random() * 180));

export default async function mockAdapter(config: InternalAxiosRequestConfig): Promise<AxiosResponse> {
  await atraso();
  const metodo = (config.method ?? 'get').toLowerCase();
  const url = (config.url ?? '').replace(/^\/api/, '').split('?')[0];
  const params = config.params instanceof URLSearchParams ? config.params : new URLSearchParams(config.params ?? {});
  const body = typeof config.data === 'string' && config.data ? JSON.parse(config.data) : config.data;

  const resposta = (status: number, data: unknown): AxiosResponse =>
    ({ data, status, statusText: String(status), headers: {}, config, request: {} });

  // usuário do token (demo-<id>)
  const token = String(config.headers?.Authorization ?? '').replace(/^Bearer demo-/, '');
  USUARIO = USUARIOS.find((u) => String(u.id) === token) ?? USUARIO;
  if (url !== '/auth/login' && !autorizado(metodo, url, USUARIO.perfil)) {
    const res = resposta(403, { status: 403, mensagem: 'Seu perfil não tem permissão para esta operação.' });
    throw new AxiosError('Acesso negado', '403', config, null, res);
  }

  for (const [m, re, h] of rotas) {
    const match = metodo === m ? url.match(re) : null;
    if (!match) continue;
    try {
      const data = await h(match, params, body);
      return resposta(metodo === 'post' ? 201 : data === undefined ? 204 : 200, data ?? null);
    } catch (e) {
      const err = e instanceof ErroHttp ? e : new ErroHttp(500, 'Erro inesperado no modo demonstração');
      const res = resposta(err.status, { timestamp: new Date().toISOString(), status: err.status, mensagem: err.message, campos: err.campos });
      res.headers = new AxiosHeaders();
      throw new AxiosError(err.message, String(err.status), config, null, res);
    }
  }
  throw new AxiosError(`Rota não simulada: ${metodo.toUpperCase()} ${url}`, '404', config, null,
    resposta(404, { mensagem: `Rota não disponível no modo demonstração: ${url}` }));
}
