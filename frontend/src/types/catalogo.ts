/** Book de EPIs da Rumo (= CatalogoEpiDTO do backend). */
export interface CatalogoEpi {
  /** ID do item no book. */
  id: number;
  tipo: string;
  epi: string;
  nomeSap: string;
  /** CA principal (o primeiro de `cas`). */
  ca: string | null;
  cas: string[];
  /** false = NA no book (uniformes, peças de reposição). */
  exigeCa: boolean;
  validadeCa: string | null;
  caVencido: boolean;
  sapFerrovia: string[];
  fabricanteRef: string | null;
  periodicidadeTrocaDias: number | null;
  codigoBarras: string | null;
  /** EPIs do estoque já vinculados a este item. */
  estoque: { id: number; codigo: string; descricao: string }[];
}

/** Resumo da importação do book (= CatalogoEpiDTO.ResultadoImportacao). */
export interface ResultadoImportacaoBook {
  /** 'planilha, aba "query (34)"' ou 'epis.json'. */
  origem: string;
  total: number;
  novos: number;
  atualizados: number;
  /** Itens que saíram do book (desativados, nunca apagados). */
  desativados: number;
  /** Linhas sem ID/nome do EPI ou com ID repetido. */
  descartadas: number;
  caValido: number;
  /** Dentro de caValido: vence em até 90 dias. */
  caVencendo: number;
  caVencido: number;
  caSemValidade: number;
  semCa: number;
  /** Itens que já tinham código de barras e continuam com ele. */
  codigosPreservados: number;
  /** Códigos passados de um ID que saiu do book para o ID novo do mesmo produto (mesmo nome SAP + CA). */
  codigosTransferidos: number;
  /** Códigos do sistema mantidos no lugar de um código diferente vindo do arquivo. */
  codigosBarrasMantidos: number;
  estoqueRevinculado: number;
  avisos: string[];
}

export interface ResumoBook { itens: number; comCodigoBarras: number }

/** Tipo do book -> categoria do estoque (sugestão; o usuário pode trocar no formulário). */
export const CATEGORIA_POR_TIPO: Record<string, string> = {
  'Auditiva': 'Proteção Auditiva',
  'Cabeça': 'Proteção da Cabeça',
  'Membros superiores': 'Proteção das Mãos',
  'Membros inferiores': 'Calçado',
  'Olhos e face': 'Proteção Visual/Facial',
  'Respiratória': 'Proteção Respiratória',
  'Uniforme': 'Uniforme',
};

/** Situação do CA: vencido, vence em até 90 dias, válido ou sem data. */
export function situacaoCa(validade: string | null | undefined, hoje = new Date()): 'vencido' | 'vencendo' | 'valido' | 'sem-data' {
  if (!validade) return 'sem-data';
  const h = hoje.toLocaleDateString('sv-SE');
  if (validade < h) return 'vencido';
  const limite = new Date(hoje); limite.setDate(limite.getDate() + 90);
  return validade < limite.toLocaleDateString('sv-SE') ? 'vencendo' : 'valido';
}
