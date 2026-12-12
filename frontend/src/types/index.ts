export type Perfil = 'ADMIN' | 'ALMOXARIFE' | 'MANUTENCAO' | 'SOLICITANTE' | 'CONSULTA' | 'ENCARREGADO';
export const PERFIL_LABEL: Record<Perfil, string> = {
  ADMIN: 'Administrador', ALMOXARIFE: 'Almoxarife', MANUTENCAO: 'Manutenção (técnico/planejador)',
  SOLICITANTE: 'Solicitante (operador)', CONSULTA: 'Consulta', ENCARREGADO: 'Encarregado de equipe',
};
/** Equipes dos encarregados (o setor do colaborador define a equipe dele). */
export const EQUIPES = [
  'Equipe Itiquira - MT (Thiago Castro)',
  'Equipe Itiquira - MT (Francineuto)',
  'Equipe Inocência - MS',
] as const;

export type StatusEstoque = 'ABAIXO_MINIMO' | 'OK' | 'ACIMA_MAXIMO';
export type TipoMovimentacao = 'ENTRADA' | 'ENTREGA' | 'DEVOLUCAO' | 'BAIXA';

export interface Usuario {
  id: number;
  nome: string;
  email: string;
  perfil: Perfil;
  /** Equipe do ENCARREGADO (ex.: "Equipe Inocência - MS"). */
  setor?: string | null;
}

export interface LoginResponse {
  token: string;
  expiraEmMinutos: number;
  usuario: Usuario;
}

export interface Epi {
  id: number;
  codigo: string;
  descricao: string;
  categoria: string;
  ca: string | null;
  validadeCa: string | null;
  estoqueMinimo: number;
  estoqueMaximo: number;
  valorUnitario: number;
  saldoAtual: number;
  /** Unidades reservadas para requisições de OS aguardando retirada. */
  saldoReservado: number;
  saldoDisponivel: number;
  valorEmEstoque: number;
  status: StatusEstoque;
  caVencido: boolean;
  observacoes: string | null;
  /** Código de barras do produto (leitor ou digitado). */
  codigoBarras: string | null;
  /** Item do Book Rumo de onde vieram CA e validade. */
  catalogoId: number | null;
}
export type EpiForm = Omit<Epi, 'id' | 'saldoAtual' | 'saldoReservado' | 'saldoDisponivel' | 'valorEmEstoque' | 'status' | 'caVencido'>;

export interface Funcionario {
  id: number;
  matricula: string;
  nome: string;
  cpf: string | null;
  cargo: string;
  setor: string | null;
  dataAdmissao: string | null;
  ativo: boolean;
  observacoes: string | null;
  itensRecebidos: number;
  custoTotal: number;
  ultimaRetirada: string | null;
  biometriaCadastrada: boolean;
  biometriaAtualizadaEm: string | null;
}
export type FuncionarioForm = Omit<Funcionario, 'id' | 'itensRecebidos' | 'custoTotal' | 'ultimaRetirada' | 'biometriaCadastrada' | 'biometriaAtualizadaEm'>;

export interface Movimentacao {
  id: number;
  data: string;
  tipo: TipoMovimentacao;
  epiId: number;
  epiCodigo: string;
  epiDescricao: string;
  epiCa: string | null;
  categoria: string;
  funcionarioId: number | null;
  funcionarioNome: string | null;
  funcionarioMatricula: string | null;
  quantidade: number;
  valorUnitario: number;
  valorTotal: number;
  documento: string | null;
  fornecedor: string | null;
  observacoes: string | null;
  registradoPor: string | null;
  /** Preenchidos quando a saída veio da retirada de uma requisição de OS. */
  ordemServicoId?: number | null;
  osNumero?: number | null;
  requisicaoId?: number | null;
  metodoValidacao?: 'FACIAL' | 'CONTINGENCIA' | null;
  scoreBiometrico?: number | null;
  criadoEm?: string | null;
}
export interface MovimentacaoForm {
  data: string;
  tipo: TipoMovimentacao;
  epiId: number | '';
  funcionarioId: number | '' | null;
  quantidade: number;
  valorUnitario: number | null;
  documento: string;
  fornecedor: string;
  observacoes: string;
}

export interface Filtro {
  inicio?: string;
  fim?: string;
  tipos?: TipoMovimentacao[];
  epiId?: number;
  funcionarioId?: number;
  categoria?: string;
  busca?: string;
  cargo?: string;
}

// ---------- Dashboards
export interface SerieMensal {
  mes: string;
  entradas: number;
  saidas: number;
  baixas: number;
  qtdEntradas: number;
  qtdSaidas: number;
}
export interface ItemRanking {
  id: number | null;
  nome: string;
  quantidade: number;
  valor: number | null;
}
export type SeveridadeAlerta = 'CRITICA' | 'ALTA' | 'MEDIA';
/**
 * Alerta acionável da Visão Geral. A lista chega ordenada por criticidade (máx. 10);
 * os totais ficam em DashVisaoGeral.episAbaixoMinimo / casVencendo90Dias.
 */
export interface Alerta {
  tipo: 'ESTOQUE' | 'CA';
  mensagem: string;      // texto pronto (compatibilidade)
  referencia: string;    // código do EPI
  epiId?: number;
  descricao?: string;
  severidade?: SeveridadeAlerta;
  saldo?: number;
  minimo?: number;
  ca?: string | null;
  validadeCa?: string | null;
}
export interface DashVisaoGeral {
  valorEmEstoque: number;
  custoSaidasPeriodo: number;
  variacaoCustoPct: number | null;
  itensEntreguesPeriodo: number;
  episAbaixoMinimo: number;
  funcionariosAtendidos: number;
  casVencendo90Dias: number;
  tendencia: SerieMensal[];
  topEpis: ItemRanking[];
  /** Ignora o filtro de categoria (a rosca é quem o aplica); respeita a equipe. */
  custoPorCategoria: ItemRanking[];
  alertas: Alerta[];
  /** Mesmos meses do período anterior: o mês i aqui corresponde ao mês i de `tendencia`. */
  tendenciaAnterior?: SerieMensal[];
  /** Entregas por categoria no período anterior de mesmo nº de dias (base de `variacaoCustoPct`). */
  custoPorCategoriaAnterior?: ItemRanking[];
}
export interface DashEstoque {
  totalItens: number;
  unidadesEmEstoque: number;
  valorEmEstoque: number;
  abaixoMinimo: number;
  acimaMaximo: number;
  caVencido: number;
  valorPorCategoria: ItemRanking[];
  statusDistribuicao: ItemRanking[];
}
export interface DashMovimentos {
  registros: number;
  quantidade: number;
  valorTotal: number;
  ticketMedio: number;
  porMes: SerieMensal[];
  porEpi: ItemRanking[];
  porFuncionario: ItemRanking[];
  porTipo: ItemRanking[];
  porFornecedor: ItemRanking[];
}
export interface DashFuncionarios {
  ativos: number;
  inativos: number;
  atendidosPeriodo: number;
  custoMedioPorFuncionario: number;
  rankingCusto: ItemRanking[];
  custoPorCargo: ItemRanking[];
}

export const CATEGORIAS = [
  'Calçado',
  'Uniforme',
  'Proteção da Cabeça',
  'Proteção das Mãos',
  'Proteção Visual/Facial',
  'Proteção Auditiva',
  'Proteção Respiratória',
  'Proteção dos Membros',
  'Outros',
  // padrão dos itens vindos de planilhas operacionais sem categoria (importação flexível do estoque)
  'Geral',
];

export const TIPO_LABEL: Record<TipoMovimentacao, string> = {
  ENTRADA: 'Entrada',
  ENTREGA: 'Entrega',
  DEVOLUCAO: 'Devolução',
  BAIXA: 'Baixa',
};
