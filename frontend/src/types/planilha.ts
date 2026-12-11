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

/** Conferência antes de importar (nada é gravado). */
export interface ResultadoValidacao {
  modulo: ModuloImportacao;
  totalLinhas: number;
  validas: number;
  novas: number;
  atualizacoes: number;
  erros: ErroLinha[];
  avisos: string[];
}

export interface EncarregadoResumo { id: number; nome: string; setor: string | null }

export const LIMITE_PLANILHA_MB = 5;
export const EXTENSOES_PLANILHA = ['.xlsx', '.csv'];

/** Colunas de cada modelo (obrigatórias primeiro na descrição do modal). */
export interface ModeloPlanilha {
  titulo: string;
  obrigatorias: string[];
  opcionais: string[];
  /** Regras que mais causam erro, mostradas em destaque no modal. */
  regras: string[];
  /** Como chamar cada registro no resumo ("colaborador", "item", "entrada"). */
  registro: [singular: string, plural: string];
}

export const MODELOS_PLANILHA: Record<ModuloImportacao, ModeloPlanilha> = {
  estoque: {
    titulo: 'Importar planilha de estoque',
    obrigatorias: ['Código', 'Descrição', 'Categoria', 'Estoque mínimo', 'Estoque máximo', 'Valor unitário (R$)'],
    opcionais: ['CA', 'Validade do CA', 'Observações'],
    regras: [
      'Código já cadastrado atualiza o item; código novo cria o item.',
      'O saldo não muda por aqui: use a importação de entradas.',
    ],
    registro: ['item', 'itens'],
  },
  colaboradores: {
    titulo: 'Importar colaboradores',
    obrigatorias: ['Matrícula', 'Nome', 'Cargo'],
    opcionais: ['CPF', 'Setor / equipe', 'Data de admissão', 'Ativo', 'Observações'],
    regras: [
      'Matrícula já cadastrada atualiza o colaborador; matrícula nova cria o cadastro.',
      'Setor / equipe: use o nome exato da equipe para o encarregado ver o colaborador.',
    ],
    registro: ['colaborador', 'colaboradores'],
  },
  entradas: {
    titulo: 'Importar entrada via planilha',
    obrigatorias: ['Data', 'Código do item', 'Quantidade', 'Nota fiscal / documento'],
    opcionais: ['Valor unitário (R$)', 'Fornecedor', 'Observações'],
    regras: [
      'Cada linha soma ao estoque do item informado.',
      'A mesma nota fiscal não pode ser lançada duas vezes para o mesmo item.',
    ],
    registro: ['entrada', 'entradas'],
  },
};
