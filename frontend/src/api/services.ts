import { http, params } from './http';
import type {
  DashEstoque, DashFuncionarios, DashMovimentos, DashVisaoGeral, Epi, EpiForm, Filtro,
  Funcionario, FuncionarioForm, LoginResponse, Movimentacao, MovimentacaoForm, StatusEstoque, Usuario,
} from '@/types';
import type { Diario, DiarioForm, DiarioMensal, DiarioMensalRequest, OrdemForm, ResultadoDiarioMensal, OrdemServico, PainelFrota, Veiculo, VeiculoForm } from '@/types/frota';
import type {
  CapturaFacial, LogBiometria, NovaRequisicao, NovaSolicitacaoEquipe, Requisicao, ResultadoRetirada, StatusBiometria, StatusRequisicao,
} from '@/types/requisicao';
import type {
  AnaliseMultipla, EncarregadoResumo, ModuloImportacao, OpcoesImportacao, ResultadoImportacao, ResultadoValidacao,
} from '@/types/planilha';
import type { CatalogoEpi, ResultadoImportacaoBook, ResumoBook } from '@/types/catalogo';

export const authApi = {
  login: (email: string, senha: string) =>
    http.post<LoginResponse>('/auth/login', { email, senha }).then((r) => r.data),
  me: () => http.get<Usuario>('/auth/me').then((r) => r.data),
  trocarSenha: (senhaAtual: string, novaSenha: string) => http.put('/auth/senha', { senhaAtual, novaSenha }),
};

/** Fábrica de CRUD REST: listar, criar, atualizar (salvar) e excluir. */
function crud<T, F>(base: string) {
  return {
    listar: (filtro: object = {}) => http.get<T[]>(base, { params: params(filtro) }).then((r) => r.data),
    criar: (dados: F) => http.post<T>(base, dados).then((r) => r.data),
    atualizar: (id: number, dados: F) => http.put<T>(`${base}/${id}`, dados).then((r) => r.data),
    excluir: (id: number) => http.delete(`${base}/${id}`),
  };
}

export type EpiFiltro = { busca?: string; categoria?: string; status?: StatusEstoque | '' };
export const epiApi = {
  ...crud<Epi, EpiForm>('/epis'),
  obter: (id: number) => http.get<Epi>(`/epis/${id}`).then((r) => r.data),
};

/** Book de EPIs da Rumo (dados no banco, consultados com login). */
export const catalogoEpiApi = {
  buscar: (busca: string, signal?: AbortSignal) =>
    http.get<CatalogoEpi[]>('/catalogo-epis', { params: { busca }, signal }).then((r) => r.data),
  resumo: () => http.get<ResumoBook>('/catalogo-epis/resumo').then((r) => r.data),
  importar: (arquivo: File) => {
    const fd = new FormData();
    fd.append('arquivo', arquivo);
    return http.post<ResultadoImportacaoBook>('/catalogo-epis/importar', fd).then((r) => r.data);
  },
  definirCodigoBarras: (id: number, codigoBarras: string) =>
    http.put<CatalogoEpi>(`/catalogo-epis/${id}/codigo-barras`, { codigoBarras }).then((r) => r.data),
};

export const funcionarioApi = {
  ...crud<Funcionario, FuncionarioForm>('/funcionarios'),
  ficha: (id: number) => http.get<Movimentacao[]>(`/funcionarios/${id}/ficha`).then((r) => r.data),
};

export const movimentacaoApi = crud<Movimentacao, MovimentacaoForm>('/movimentacoes');

// ---------------------------------------------------------------- Gestão de Frotas
export const veiculoApi = {
  ...crud<Veiculo, VeiculoForm>('/frota/veiculos'),
  excluir: (id: number) => http.delete<{ excluido: boolean }>(`/frota/veiculos/${id}`).then((r) => r.data),
  registrarRevisao: (id: number, data: string, medidor: number) =>
    http.post<Veiculo>(`/frota/veiculos/${id}/revisao`, { data, medidor }).then((r) => r.data),
  marcarDiario: (id: number, mes: string, entregue: boolean) =>
    http.put(`/frota/veiculos/${id}/diarios/${mes}`, { entregue }),
};
export const diarioApi = {
  ...crud<Diario, DiarioForm>('/frota/diarios'),
  /** Grade mensal (modelo Trans Jobes) de uma frota. */
  mensal: (veiculoId: number, mes: string, signal?: AbortSignal) =>
    http.get<DiarioMensal>('/frota/diarios/mensal', { params: { veiculoId, mes }, signal }).then((r) => r.data),
  /** Grava a grade do mês de uma vez (tudo ou nada). */
  salvarMensal: (req: DiarioMensalRequest) =>
    http.put<ResultadoDiarioMensal>('/frota/diarios/mensal', req).then((r) => r.data),
};
/** A OS pode levar junto uma nova requisição de materiais (reserva o estoque ao salvar). */
type OrdemPayload = OrdemForm & { requisicao?: NovaRequisicao | null };
export const ordemApi = crud<OrdemServico, OrdemPayload>('/frota/ordens');

// ---------------------------------------------------------------- Requisições de materiais / retirada
export const requisicaoApi = {
  /** equipe=true: só solicitações de equipe (sem OS). Para o encarregado o servidor impõe a equipe dele. */
  listar: (f: { status?: StatusRequisicao | ''; ordemId?: number; setor?: string; equipe?: boolean; inicio?: string; fim?: string } = {}) =>
    http.get<Requisicao[]>('/requisicoes', { params: params(f) }).then((r) => r.data),
  setores: () => http.get<string[]>('/requisicoes/setores').then((r) => r.data),
  /** Solicitação de equipe + fotos numa única requisição multipart (parte "dados" em JSON + partes "fotos"). */
  solicitar: (d: NovaSolicitacaoEquipe, fotos: File[]) => {
    const fd = new FormData();
    fd.append('dados', new Blob([JSON.stringify(d)], { type: 'application/json' }));
    fotos.forEach((f) => fd.append('fotos', f, f.name));
    return http.post<Requisicao>('/requisicoes/solicitacao', fd).then((r) => r.data);
  },
  /** Foto anexada (com o token): devolve um Blob para exibir via URL.createObjectURL. */
  anexo: (id: number, anexoId: number) =>
    http.get<Blob>(`/requisicoes/${id}/anexos/${anexoId}`, { responseType: 'blob' }).then((r) => r.data),
  buscar: (id: number) => http.get<Requisicao>(`/requisicoes/${id}`).then((r) => r.data),
  auditoria: (id: number) => http.get<LogBiometria[]>(`/requisicoes/${id}/auditoria`).then((r) => r.data),
  cancelar: (id: number, motivo?: string) => http.post<Requisicao>(`/requisicoes/${id}/cancelar`, { motivo }).then((r) => r.data),
  /** Nova requisição para uma OS já aberta. */
  criar: (ordemServicoId: number, d: NovaRequisicao) =>
    http.post<Requisicao>('/requisicoes', { ordemServicoId, ...d }).then((r) => r.data),
  /** Altera itens/quantidades antes da retirada (a reserva é ajustada pela diferença). */
  atualizar: (id: number, d: NovaRequisicao) => http.put<Requisicao>(`/requisicoes/${id}`, d).then((r) => r.data),
  aprovar: (id: number) => http.post<Requisicao>(`/requisicoes/${id}/aprovar`).then((r) => r.data),
  rejeitar: (id: number, motivo: string) => http.post<Requisicao>(`/requisicoes/${id}/rejeitar`, { motivo }).then((r) => r.data),
  retirarFacial: (id: number, funcionarioId: number, c: CapturaFacial) =>
    http.post<ResultadoRetirada>(`/requisicoes/${id}/retirada/facial`, { funcionarioId, ...c }).then((r) => r.data),
  retirarContingencia: (id: number, d: { funcionarioId: number; pin: string; supervisorEmail: string; supervisorSenha: string; justificativa: string }) =>
    http.post<ResultadoRetirada>(`/requisicoes/${id}/retirada/contingencia`, d).then((r) => r.data),
};

export const biometriaApi = {
  status: (funcionarioId: number) =>
    http.get<StatusBiometria>(`/funcionarios/${funcionarioId}/biometria`).then((r) => r.data),
  cadastrar: (funcionarioId: number, d: { amostras: number[][]; scoreDeteccao: number; consentimento: boolean; versaoTermo: string; pin: string }) =>
    http.put<StatusBiometria>(`/funcionarios/${funcionarioId}/biometria`, d).then((r) => r.data),
  revogar: (funcionarioId: number) => http.delete(`/funcionarios/${funcionarioId}/biometria`),
};
export const frotaDashboardApi = {
  painel: (f: { inicio?: string; fim?: string; tipo?: string }) =>
    http.get<PainelFrota>('/frota/dashboard', { params: params(f) }).then((r) => r.data),
};

export const dashboardApi = {
  /** Filtros: período, categoria e equipe (setor: só entregas a funcionários). */
  visaoGeral: (f: Filtro & { setor?: string }) =>
    http.get<DashVisaoGeral>('/dashboard/visao-geral', { params: params(f) }).then((r) => r.data),
  estoque: (categoria?: string) =>
    http.get<DashEstoque>('/dashboard/estoque', { params: params({ categoria }) }).then((r) => r.data),
  movimentacoes: (f: Filtro) =>
    http.get<DashMovimentos>('/dashboard/movimentacoes', { params: params(f) }).then((r) => r.data),
  funcionarios: (f: Filtro) =>
    http.get<DashFuncionarios>('/dashboard/funcionarios', { params: params(f) }).then((r) => r.data),
};

// ---------------------------------------------------------------- Planilhas (importação / exportação .xlsx)
export type FiltroExportEstoque = { busca?: string; categoria?: string; status?: StatusEstoque | '' };
export type FiltroExportColaboradores = { busca?: string; cargo?: string; ativo?: boolean | ''; setor?: string };
export type FiltroExportMovimentacoes = Filtro & { busca?: string; setor?: string; encarregadoId?: number };

/** Respostas de erro de requisições blob chegam como Blob: converte para JSON para o mensagemErro funcionar. */
async function erroDeBlob(e: unknown): Promise<never> {
  const err = e as { response?: { data?: unknown } };
  if (err.response?.data instanceof Blob) {
    try { err.response.data = JSON.parse(await err.response.data.text()); } catch { /* mantém */ }
  }
  throw e;
}

/** Salva o .xlsx com o nome enviado pelo servidor (Content-Disposition) ou o nome padrão. */
export function salvarArquivo(blob: Blob, nome: string) {
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = nome;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}

function nomeDoArquivo(cabecalho: unknown, padrao: string) {
  const v = String(cabecalho ?? '');
  const utf = /filename\*=UTF-8''([^;]+)/i.exec(v);
  if (utf) return decodeURIComponent(utf[1]);
  const simples = /filename="?([^";]+)"?/i.exec(v);
  return simples ? simples[1] : padrao;
}

async function baixar(url: string, filtro: object, padrao: string) {
  try {
    const r = await http.get<Blob>(url, { params: params(filtro), responseType: 'blob' });
    salvarArquivo(r.data, nomeDoArquivo(r.headers['content-disposition'], padrao));
  } catch (e) {
    return erroDeBlob(e);
  }
}

const hoje = () => new Date().toLocaleDateString('sv-SE');

function formImportacao(arquivo: File, o: OpcoesImportacao) {
  const fd = new FormData();
  fd.append('arquivo', arquivo);
  if (o.destinos) fd.append('destinos', JSON.stringify(o.destinos));
  if (o.rotas && Object.keys(o.rotas).length) fd.append('rotas', JSON.stringify(o.rotas));
  if (o.origem) fd.append('origem', o.origem);
  return fd;
}

export const planilhaApi = {
  /** Prévia da importação com vários destinos: para onde vai cada aba e o que cada destino recebe (nada é gravado). */
  analisar: (arquivo: File, o: OpcoesImportacao, signal?: AbortSignal) =>
    http.post<AnaliseMultipla>('/planilhas/analisar', formImportacao(arquivo, o), { signal }).then((r) => r.data),
  /** Grava os destinos marcados numa transação só. */
  importarVarios: (arquivo: File, o: OpcoesImportacao) =>
    http.post<AnaliseMultipla>('/planilhas/importar', formImportacao(arquivo, o)).then((r) => r.data),
  baixarModelo: (modulo: ModuloImportacao) => baixar(`/planilhas/${modulo}/modelo`, {}, `modelo-importacao-${modulo}.xlsx`),
  /** {@code aba}: aba do .xlsx escolhida pelo usuário; sem ela o servidor detecta a aba de dados. */
  importar: (modulo: ModuloImportacao, arquivo: File, aba?: string | null) => {
    const fd = new FormData();
    fd.append('arquivo', arquivo);
    if (aba) fd.append('aba', aba);
    return http.post<ResultadoImportacao>(`/planilhas/${modulo}/importar`, fd).then((r) => r.data);
  },
  /** Confere o arquivo como a importação faria, sem gravar nada. */
  validar: (modulo: ModuloImportacao, arquivo: File, signal?: AbortSignal, aba?: string | null) => {
    const fd = new FormData();
    fd.append('arquivo', arquivo);
    if (aba) fd.append('aba', aba);
    return http.post<ResultadoValidacao>(`/planilhas/${modulo}/validar`, fd, { signal }).then((r) => r.data);
  },
  exportarEstoque: (f: FiltroExportEstoque) => baixar('/planilhas/estoque/exportar', f, `estoque-${hoje()}.xlsx`),
  exportarColaboradores: (f: FiltroExportColaboradores) => baixar('/planilhas/colaboradores/exportar', f, `colaboradores-${hoje()}.xlsx`),
  exportarMovimentacoes: (f: FiltroExportMovimentacoes) => baixar('/planilhas/movimentacoes/exportar', f, `movimentacoes-${hoje()}.xlsx`),
  /** Visão Geral com os filtros da tela: .xlsx (uma aba por bloco) ou .csv (seções, ; e vírgula decimal). */
  exportarVisaoGeral: (f: { inicio?: string; fim?: string; categoria?: string; setor?: string }, formato: 'xlsx' | 'csv') =>
    baixar('/planilhas/visao-geral/exportar', { ...f, formato }, `visao-geral-${hoje()}.${formato}`),
  encarregados: () => http.get<EncarregadoResumo[]>('/planilhas/encarregados').then((r) => r.data),
};
