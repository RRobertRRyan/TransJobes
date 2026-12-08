export type StatusRequisicao = 'SOLICITADA' | 'AGUARDANDO_RETIRADA' | 'RETIRADO' | 'CANCELADA' | 'REJEITADA';
export type MetodoValidacao = 'FACIAL' | 'CONTINGENCIA';
/** ENTREGA: primeira entrega/necessidade nova · TROCA: substituição de EPI desgastado/danificado. */
export type TipoRequisicao = 'ENTREGA' | 'TROCA';
export const TIPO_REQ_LABEL: Record<TipoRequisicao, string> = { ENTREGA: 'Entrega', TROCA: 'Troca / substituição' };

export interface AnexoRequisicao {
  id: number;
  nomeOriginal: string;
  contentType: string;
  tamanhoBytes: number;
  enviadoEm: string;
  enviadoPor: string | null;
}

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
  /** null para o perfil ENCARREGADO (o servidor não envia valores). */
  valorUnitario: number | null;
  valorTotal: number | null;
  movimentacaoId: number | null;
}

export interface Requisicao {
  id: number;
  /** null = solicitação de equipe (encarregado), sem OS da frota. */
  ordemServicoId: number | null;
  osNumero: number | null;
  osDescricao: string | null;
  osStatus: string | null;
  equipamento: string | null;
  status: StatusRequisicao;
  funcionarioAutorizadoId: number | null;
  funcionarioAutorizadoNome: string | null;
  funcionarioAutorizadoMatricula: string | null;
  observacoes: string | null;
  criadoPor: string | null;
  criadoEm: string;
  itens: RequisicaoItem[];
  valorEstimado: number | null;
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
  setor: string | null;
  tipo: TipoRequisicao;
  anexos: AnexoRequisicao[];
}

/** Título curto: "OS 123" ou "Equipe Inocência - MS". */
export const origemReq = (r: Pick<Requisicao, 'osNumero' | 'setor'>) => (r.osNumero != null ? `OS ${r.osNumero}` : r.setor ?? 'Equipe');

/** Solicitação de equipe (encarregado), enviada com as fotos. */
export interface NovaSolicitacaoEquipe {
  itens: { epiId: number; quantidade: number }[];
  funcionarioId: number;
  tipo: TipoRequisicao;
  observacoes?: string;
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
