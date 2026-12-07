export type StatusRequisicao = 'SOLICITADA' | 'AGUARDANDO_RETIRADA' | 'RETIRADO' | 'CANCELADA' | 'REJEITADA';
export type MetodoValidacao = 'FACIAL' | 'CONTINGENCIA';

export const STATUS_REQ_LABEL: Record<StatusRequisicao, string> = {
  SOLICITADA: 'Aguardando aprovação',
  AGUARDANDO_RETIRADA: 'Reservado · aguardando retirada',
  RETIRADO: 'Retirado',
  CANCELADA: 'Cancelada',
  REJEITADA: 'Rejeitada',
};
export const STATUS_REQ_BADGE: Record<StatusRequisicao, string> = {
  SOLICITADA: 'badge--info', AGUARDANDO_RETIRADA: 'badge--alerta', RETIRADO: 'badge--ok', CANCELADA: 'badge--neutro', REJEITADA: 'badge--perigo',
};
/** Ainda não baixada: itens podem ser alterados ou cancelados. */
export const reqEditavel = (r: { status: StatusRequisicao }) => r.status === 'SOLICITADA' || r.status === 'AGUARDANDO_RETIRADA';
export const METODO_LABEL: Record<MetodoValidacao, string> = { FACIAL: 'Biometria facial', CONTINGENCIA: 'Contingência' };

export interface RequisicaoItem {
  id: number;
  epiId: number;
  epiCodigo: string;
  epiDescricao: string;
  epiCa: string | null;
  quantidade: number;
  saldoAtual: number;
  valorUnitario: number;
  valorTotal: number;
  movimentacaoId: number | null;
}

export interface Requisicao {
  id: number;
  ordemServicoId: number;
  osNumero: number;
  osDescricao: string;
  osStatus: string;
  equipamento: string;
  status: StatusRequisicao;
  funcionarioAutorizadoId: number | null;
  funcionarioAutorizadoNome: string | null;
  funcionarioAutorizadoMatricula: string | null;
  observacoes: string | null;
  criadoPor: string | null;
  criadoEm: string;
  itens: RequisicaoItem[];
  valorEstimado: number;
  retiradoEm: string | null;
  retiradoPorId: number | null;
  retiradoPorNome: string | null;
  metodoValidacao: MetodoValidacao | null;
  scoreBiometrico: number | null;
  atendidoPor: string | null;
  autorizadoPor: string | null;
  justificativa: string | null;
  valorTotal: number | null;
  canceladoEm: string | null;
  retiradoPorMatricula: string | null;
  canceladoPor: string | null;
  motivoCancelamento: string | null;
  analisadoPor: string | null;
  analisadoEm: string | null;
  atualizadoPor: string | null;
  atualizadoEm: string | null;
}

/** Enviada junto com a OS ao salvar. */
export interface NovaRequisicao {
  itens: { epiId: number; quantidade: number }[];
  funcionarioAutorizadoId: number | null;
  observacoes?: string;
}

export interface ResultadoRetirada {
  aprovado: boolean;
  mensagem: string;
  score: number | null;
  tentativasRestantes: number | null;
  requisicao: Requisicao;
}

export interface LogBiometria {
  id: number;
  dataHora: string;
  evento: 'CADASTRO' | 'REVOGACAO' | 'RETIRADA_FACIAL' | 'RETIRADA_CONTINGENCIA';
  sucesso: boolean;
  funcionarioId: number | null;
  score: number | null;
  distancia: number | null;
  motivo: string | null;
  ip: string | null;
}

export interface StatusBiometria {
  cadastrada: boolean;
  pinCadastrado: boolean;
  amostras: number | null;
  modelo: string | null;
  consentimentoEm: string | null;
  consentimentoVersao: string | null;
  atualizadoEm: string | null;
}

/** Captura ao vivo produzida pela câmera (descritores 128-d + qualidade + prova de vida). */
export interface CapturaFacial {
  amostras: number[][];
  scoreDeteccao: number;
  vivacidadeAprovada: boolean;
}
