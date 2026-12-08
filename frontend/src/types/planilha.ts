/** Importação/exportação de planilhas. As colunas espelham o ModeloPlanilha do backend (fonte da verdade). */

export type ModuloImportacao = 'estoque' | 'colaboradores' | 'entradas';

export interface ErroLinha { linha: number; mensagem: string }

export interface ResultadoImportacao {
  modulo: ModuloImportacao;
  totalLinhas: number;
  importadas: number;
  criadas: number;
  atualizadas: number;
  erros: ErroLinha[];
  avisos: string[];
}

export interface EncarregadoResumo { id: number; nome: string; setor: string | null }

export const LIMITE_PLANILHA_MB = 5;
export const EXTENSOES_PLANILHA = ['.xlsx', '.csv'];

/** Colunas de cada modelo (obrigatórias primeiro na descrição do modal). */
export const MODELOS_PLANILHA: Record<ModuloImportacao, { titulo: string; obrigatorias: string[]; opcionais: string[]; dica: string }> = {
  estoque: {
    titulo: 'Importar planilha de estoque',
    obrigatorias: ['Código', 'Descrição', 'Categoria', 'Estoque mínimo', 'Estoque máximo', 'Valor unitário (R$)'],
    opcionais: ['CA', 'Validade do CA', 'Observações'],
    dica: 'Código já cadastrado atualiza o item; código novo cria o item. O saldo não muda (use as entradas).',
  },
  colaboradores: {
    titulo: 'Importar colaboradores',
    obrigatorias: ['Matrícula', 'Nome', 'Cargo'],
    opcionais: ['CPF', 'Setor / equipe', 'Data de admissão', 'Ativo', 'Observações'],
    dica: 'Matrícula já cadastrada atualiza o colaborador. Use o nome exato da equipe para o encarregado enxergá-lo.',
  },
  entradas: {
    titulo: 'Importar entrada via planilha',
    obrigatorias: ['Data', 'Código do item', 'Quantidade', 'Nota fiscal / documento'],
    opcionais: ['Valor unitário (R$)', 'Fornecedor', 'Observações'],
    dica: 'Cada linha soma ao estoque do item. A mesma nota fiscal não pode ser lançada duas vezes para o mesmo item.',
  },
};
