import { http, params } from './http';
import type {
  DashEstoque, DashFuncionarios, DashMovimentos, DashVisaoGeral, Epi, EpiForm, Filtro,
  Funcionario, FuncionarioForm, LoginResponse, Movimentacao, MovimentacaoForm, StatusEstoque, Usuario,
} from '@/types';
import type { Diario, DiarioForm, OrdemForm, OrdemServico, PainelFrota, Veiculo, VeiculoForm } from '@/types/frota';
import type {
  CapturaFacial, LogBiometria, NovaRequisicao, Requisicao, ResultadoRetirada, StatusBiometria, StatusRequisicao,
} from '@/types/requisicao';

export const authApi = {
  login: (email: string, senha: string) =>
    http.post<LoginResponse>('/auth/login', { email, senha }).then((r) => r.data),
  me: () => http.get<Usuario>('/auth/me').then((r) => r.data),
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
export const epiApi = crud<Epi, EpiForm>('/epis');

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
export const diarioApi = crud<Diario, DiarioForm>('/frota/diarios');
/** A OS pode levar junto uma nova requisição de materiais (reserva o estoque ao salvar). */
type OrdemPayload = OrdemForm & { requisicao?: NovaRequisicao | null };
export const ordemApi = crud<OrdemServico, OrdemPayload>('/frota/ordens');

// ---------------------------------------------------------------- Requisições de materiais / retirada
export const requisicaoApi = {
  listar: (f: { status?: StatusRequisicao | ''; ordemId?: number } = {}) =>
    http.get<Requisicao[]>('/requisicoes', { params: params(f) }).then((r) => r.data),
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
  visaoGeral: (f: Filtro) =>
    http.get<DashVisaoGeral>('/dashboard/visao-geral', { params: params(f) }).then((r) => r.data),
  estoque: (categoria?: string) =>
    http.get<DashEstoque>('/dashboard/estoque', { params: params({ categoria }) }).then((r) => r.data),
  movimentacoes: (f: Filtro) =>
    http.get<DashMovimentos>('/dashboard/movimentacoes', { params: params(f) }).then((r) => r.data),
  funcionarios: (f: Filtro) =>
    http.get<DashFuncionarios>('/dashboard/funcionarios', { params: params(f) }).then((r) => r.data),
};
