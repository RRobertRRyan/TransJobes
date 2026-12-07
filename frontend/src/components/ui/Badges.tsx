import type { StatusOS, StatusRevisao } from '@/types/frota';
import { REVISAO_LABEL, STATUS_OS_LABEL } from '@/types/frota';
import type { StatusEstoque, TipoMovimentacao } from '@/types';
import { TIPO_LABEL } from '@/types';

const STATUS: Record<StatusEstoque, [string, string]> = {
  ABAIXO_MINIMO: ['badge--perigo', 'Abaixo do mínimo'],
  OK: ['badge--ok', 'OK'],
  ACIMA_MAXIMO: ['badge--alerta', 'Acima do máximo'],
};

export const StatusBadge = ({ status }: { status: StatusEstoque }) => (
  <span className={`badge ${STATUS[status][0]}`}>{STATUS[status][1]}</span>
);

const TIPO: Record<TipoMovimentacao, string> = {
  ENTRADA: 'badge--ok',
  ENTREGA: 'badge--neutro',
  DEVOLUCAO: 'badge--alerta',
  BAIXA: 'badge--perigo',
};

export const TipoBadge = ({ tipo }: { tipo: TipoMovimentacao }) => (
  <span className={`badge ${TIPO[tipo]}`}>{TIPO_LABEL[tipo]}</span>
);

export const AtivoBadge = ({ ativo }: { ativo: boolean }) => (
  <span className={`badge ${ativo ? 'badge--ok' : 'badge--neutro'}`}>{ativo ? 'Ativo' : 'Inativo'}</span>
);


const REV: Record<StatusRevisao, string> = {
  EM_DIA: 'badge--ok', EM_ATENCAO: 'badge--alerta', VENCIDO: 'badge--perigo', SEM_REGISTRO: 'badge--neutro',
};
export const RevisaoBadge = ({ status }: { status: StatusRevisao }) => (
  <span className={`badge ${REV[status]}`}>{REVISAO_LABEL[status]}</span>
);

const OS: Record<StatusOS, string> = {
  PENDENTE: 'badge--alerta', EM_ANDAMENTO: 'badge--info', CONCLUIDA: 'badge--ok', CANCELADA: 'badge--neutro',
};
export const StatusOSBadge = ({ status }: { status: StatusOS }) => (
  <span className={`badge ${OS[status]}`}>{STATUS_OS_LABEL[status]}</span>
);
