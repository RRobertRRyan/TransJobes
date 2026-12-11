import type { ItemRanking } from './index';

export type TipoVeiculo = 'VEICULO' | 'MAQUINA';
export type StatusRevisao = 'EM_DIA' | 'EM_ATENCAO' | 'VENCIDO' | 'SEM_REGISTRO';
export type StatusOS = 'PENDENTE' | 'EM_ANDAMENTO' | 'CONCLUIDA' | 'CANCELADA';
export type TipoOS = 'CORRETIVA' | 'PREVENTIVA';

export interface Veiculo {
  id: number;
  frotaNumero: string;
  tipo: TipoVeiculo;
  unidade: 'km' | 'h';
  equipamento: string;
  marca: string | null;
  modelo: string | null;
  anoFabricacao: number | null;
  placa: string | null;
  ativo: boolean;
  medidorAtual: number | null;
  dataUltimaRevisao: string | null;
  medidorUltimaRevisao: number | null;
  intervaloRevisao: number;
  validadeRevisaoMeses: number;
  medidorProximaRevisao: number | null;
  validadeRevisao: string | null;
  diasParaVencer: number | null;
  statusRevisao: StatusRevisao;
  observacoes: string | null;
  diarios: Record<string, boolean>;
}
export interface VeiculoForm {
  frotaNumero: string;
  tipo: TipoVeiculo;
  equipamento: string;
  marca: string;
  modelo: string;
  anoFabricacao: number | '';
  placa: string;
  ativo: boolean;
  medidorAtual: number | '';
  dataUltimaRevisao: string;
  medidorUltimaRevisao: number | '';
  intervaloRevisao: number | '';
  validadeRevisaoMeses: number | '';
  observacoes: string;
}

export interface Diario {
  id: number;
  data: string;
  veiculoId: number;
  frotaNumero: string;
  equipamento: string;
  tipo: TipoVeiculo;
  unidade: 'km' | 'h';
  placa: string | null;
  funcionarioId: number | null;
  motorista: string | null;
  medidorSaida: number;
  medidorRetorno: number | null;
  rodado: number | null;
  destino: string | null;
  litros: number;
  valorCombustivel: number;
  origem: 'DIARIO' | 'CONSOLIDADO';
  emUso: boolean;
  observacoes: string | null;
  assinatura: string | null;
}

/** Diário mensal de uma frota (grade do modelo Trans Jobes). */
export interface DiarioMensal {
  mes: string;
  veiculoId: number;
  frotaNumero: string;
  equipamento: string;
  modelo: string | null;
  placa: string | null;
  tipo: TipoVeiculo;
  unidade: 'km' | 'h';
  funcionarioId: number | null;
  motorista: string | null;
  /** último km/horímetro antes do mês: sugere a saída do dia 1 */
  medidorAnterior: number | null;
  lancamentos: Diario[];
  /** resumos mensais migrados da planilha (não editáveis na grade) */
  consolidados: number;
}

/** Linha enviada na gravação em lote. id + sem conteúdo = excluir o lançamento. */
export interface DiarioMensalLinha {
  id: number | null;
  dia: number;
  medidorSaida: number | null;
  medidorRetorno: number | null;
  litros: number | null;
  valorCombustivel: number | null;
  assinatura: string | null;
  descricao: string | null;
}

export interface DiarioMensalRequest {
  veiculoId: number;
  mes: string;
  funcionarioId: number | null;
  motoristaNome: string | null;
  linhas: DiarioMensalLinha[];
}

export interface ResultadoDiarioMensal {
  criados: number;
  atualizados: number;
  excluidos: number;
  diario: DiarioMensal;
}

export interface DiarioForm {
  data: string;
  veiculoId: number | '';
  funcionarioId: number | '';
  motoristaNome: string;
  medidorSaida: number | '';
  medidorRetorno: number | '';
  destino: string;
  litros: number | '';
  valorCombustivel: number | '';
  observacoes: string;
}

export interface OrdemServico {
  id: number;
  numero: number;
  dataAbertura: string;
  diasAberto: number;
  solicitante: string;
  descricao: string;
  veiculoId: number;
  frotaNumero: string;
  equipamento: string;
  tipo: TipoOS;
  status: StatusOS;
  prioridade: number | null;
  dataConclusao: string | null;
  custoPecas: number;
  custoMaoObra: number;
  custoTotal: number;
  observacoes: string | null;
  /** Requisições de materiais aguardando retirada no almoxarifado. */
  requisicoesPendentes: number;
  /** Solicitações de materiais (perfil solicitante) aguardando aprovação. */
  requisicoesAguardandoAprovacao: number;
  /** custoPecas = custoPecasExterno (digitado) + custoPecasAlmoxarifado (baixas da retirada). */
  custoPecasExterno: number;
  custoPecasAlmoxarifado: number;
  /** Estimativa dos itens reservados/solicitados ainda não baixados (não entra no custo). */
  custoPecasReservado: number;
}
export interface OrdemForm {
  numero: number | '';
  dataAbertura: string;
  solicitante: string;
  descricao: string;
  veiculoId: number | '';
  tipo: TipoOS;
  status: StatusOS;
  prioridade: number | '';
  dataConclusao: string;
  /** Compras externas/avulsas; o custo de peças do almoxarifado é automático. */
  custoPecasExterno: number | '';
  custoMaoObra: number | '';
  observacoes: string;
}

export interface SerieFrota {
  mes: string;
  rodadoKm: number;
  rodadoHoras: number;
  litros: number;
  combustivel: number;
  manutencao: number;
}
export interface Trabalhado {
  veiculoId: number;
  frotaNumero: string;
  equipamento: string;
  unidade: 'km' | 'h';
  rodado: number;
  litros: number;
  combustivel: number;
  consumoMedio: number | null;
  dias: number;
}
export interface PainelFrota {
  frotasAtivas: number;
  osAbertas: number;
  revisoesAVencer: number;
  revisoesVencidas: number;
  kmRodados: number;
  horasTrabalhadas: number;
  custoCombustivel: number;
  custoManutencao: number;
  emUso: number;
  /** Card "Diários de bordo": mês de referência (yyyy-MM), sempre o anterior ao atual. */
  diariosMesReferencia: string;
  diariosEntregues: number;
  diariosNaoEntregues: number;
  /** Frotas ativas sem marcação no mês de referência. */
  diariosSemRegistro: number;
  porMes: SerieFrota[];
  trabalhados: Trabalhado[];
  revisoes: ItemRanking[];
  osPorStatus: ItemRanking[];
}

export const REVISAO_LABEL: Record<StatusRevisao, string> = {
  EM_DIA: 'Em dia', EM_ATENCAO: 'Em atenção', VENCIDO: 'Vencida', SEM_REGISTRO: 'Sem registro',
};
export const STATUS_OS_LABEL: Record<StatusOS, string> = {
  PENDENTE: 'Pendente', EM_ANDAMENTO: 'Em andamento', CONCLUIDA: 'Concluída', CANCELADA: 'Cancelada',
};
export const PRIORIDADE_LABEL: Record<number, string> = { 1: '1 · Urgente', 2: '2 · Alta', 3: '3 · Normal' };
export const TIPO_VEICULO_LABEL: Record<TipoVeiculo, string> = { VEICULO: 'Veículo', MAQUINA: 'Máquina' };
