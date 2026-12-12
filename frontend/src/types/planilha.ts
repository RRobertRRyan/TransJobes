/** Importação/exportação de planilhas. As colunas espelham o ModeloPlanilha do backend (fonte da verdade). */

export type ModuloImportacao = 'estoque' | 'colaboradores' | 'entradas' | 'veiculos';

export interface ErroLinha { linha: number; mensagem: string; /** aba de origem (importação com várias abas) */ aba?: string | null }

/** Destinos da importação com vários destinos (a mesma planilha alimenta várias telas). */
export type DestinoImportacao = 'colaboradores' | 'estoque' | 'entradas' | 'veiculos'
  | 'ordens-servico' | 'diario-bordo' | 'revisoes' | 'entregas-diario';

export const DESTINOS_IMPORTACAO: { destino: DestinoImportacao; titulo: string }[] = [
  { destino: 'colaboradores', titulo: 'Funcionários' },
  { destino: 'estoque', titulo: 'Estoque' },
  { destino: 'entradas', titulo: 'Entradas' },
  { destino: 'veiculos', titulo: 'Veículos' },
  { destino: 'ordens-servico', titulo: 'Ordens de serviço' },
  { destino: 'diario-bordo', titulo: 'Diário de bordo' },
  { destino: 'revisoes', titulo: 'Revisões' },
  { destino: 'entregas-diario', titulo: 'Entregas do diário' },
];

/** Uma aba do arquivo e para onde ela vai. */
export interface AbaRoteada {
  nome: string;
  linhaCabecalho: number | null;
  linhas: number;
  /** destinos reconhecidos pelas colunas */
  detectados: DestinoImportacao[];
  /** destinos usados (os detectados ou a escolha do usuário); vazio = ignorada */
  destinos: DestinoImportacao[];
  colunas: string[];
  motivo: string | null;
}

/** O que vai (prévia) ou foi (importação) para um destino. */
export interface ResumoDestino {
  destino: DestinoImportacao;
  titulo: string;
  selecionado: boolean;
  abas: string[] | null;
  linhas: number;
  novos: number;
  atualizados: number;
  complementados: number;
  consolidados: number;
  semAlteracao: number;
  /** linhas válidas que não geram registro (entrada sem NF ou já lançada) */
  ignoradas: number;
  erros: ErroLinha[];
  avisos: string[];
}

export interface AnaliseMultipla { abas: AbaRoteada[]; destinos: ResumoDestino[]; gravado: boolean }

/** Escolhas do usuário na prévia: destinos marcados e destino de cada aba (lista vazia = ignorar). */
export interface OpcoesImportacao {
  destinos?: DestinoImportacao[] | null;
  rotas?: Record<string, DestinoImportacao[]>;
  origem?: ModuloImportacao;
}

export interface ResultadoImportacao {
  modulo: ModuloImportacao;
  totalLinhas: number;
  importadas: number;
  criadas: number;
  atualizadas: number;
  erros: ErroLinha[];
  avisos: string[];
  /** Itens que já existiam e só tiveram campos vazios preenchidos (importação flexível do estoque). */
  complementadas?: number;
  /** Linhas repetidas do mesmo item, somadas a outra linha (o item não é duplicado). */
  consolidadas?: number;
  /** Itens já cadastrados sem nada a completar. */
  semAlteracao?: number;
  /** Abas do arquivo .xlsx e a aba lida. */
  abas?: string[];
  aba?: string | null;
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
  complementacoes?: number;
  consolidadas?: number;
  semAlteracao?: number;
  abas?: string[];
  aba?: string | null;
}

export interface EncarregadoResumo { id: number; nome: string; setor: string | null }

export const LIMITE_PLANILHA_MB = 20;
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
  /**
   * Importação flexível: aceita planilhas operacionais (aba e linha do cabeçalho detectadas, outros nomes de
   * coluna). {@code cabecalhoModelo} é o cabeçalho da planilha modelo, que segue com as colunas de sempre.
   */
  flexivel?: { cabecalhoModelo: string[] };
}

export const MODELOS_PLANILHA: Record<ModuloImportacao, ModeloPlanilha> = {
  estoque: {
    titulo: 'Importar planilha de estoque',
    obrigatorias: ['Descrição'],
    opcionais: ['Código', 'Categoria', 'Estoque mínimo', 'Estoque máximo', 'Valor unitário (R$)', 'CA', 'Validade do CA', 'Observações'],
    regras: [
      'Aceita a planilha modelo ou planilhas de controle (ex.: Recebimentos, Compras Diretas, Pedidos): a aba de dados e a linha do cabeçalho são encontradas sozinhas.',
      'Descrição também vale como Item, Produto ou Item/Descrição. Sem código, o item novo recebe um código automático.',
      'Valor unitário: a coluna própria ou o valor total da linha ÷ quantidade (Valor_NF, Valor Total (R$)). Sem valor, R$ 0,00; sem categoria, "Geral"; mínimo e máximo, 0.',
      'Item já cadastrado (mesmo código ou mesma descrição, sem diferença de acento ou maiúsculas) não é duplicado: só os campos vazios são completados. Linhas repetidas viram um item só.',
      'Na planilha modelo completa, o código atualiza o item inteiro. O saldo não muda por aqui: use a importação de entradas.',
    ],
    registro: ['item', 'itens'],
    flexivel: {
      cabecalhoModelo: ['Código *', 'Descrição *', 'Categoria *', 'CA', 'Validade do CA', 'Estoque mínimo *', 'Estoque máximo *',
        'Valor unitário (R$) *', 'Observações'],
    },
  },
  colaboradores: {
    titulo: 'Importar colaboradores',
    obrigatorias: ['Matrícula', 'Nome', 'Cargo'],
    opcionais: ['CPF', 'Setor / equipe', 'Data de admissão', 'Ativo', 'Observações'],
    regras: [
      'Na planilha modelo, a matrícula já cadastrada atualiza o colaborador. Em outras planilhas o colaborador é achado pela matrícula, CPF ou nome, e só os campos vazios são completados.',
      'Setor / equipe: use o nome exato da equipe para o encarregado ver o colaborador.',
    ],
    registro: ['colaborador', 'colaboradores'],
  },
  entradas: {
    titulo: 'Importar entrada via planilha',
    obrigatorias: ['Data', 'Código do item', 'Quantidade', 'Nota fiscal / documento'],
    opcionais: ['Valor unitário (R$)', 'Fornecedor', 'Observações'],
    regras: [
      'Cada linha soma ao estoque do item, achado pelo código ou pela descrição (Item, Produto).',
      'A mesma nota fiscal não é lançada duas vezes para o mesmo item; linha sem nota fiscal não é lançada.',
    ],
    registro: ['entrada', 'entradas'],
  },
  veiculos: {
    titulo: 'Importar planilha de frota',
    obrigatorias: ['Frota nº'],
    opcionais: ['Equipamento', 'Tipo', 'Marca', 'Modelo', 'Ano de fabricação', 'Placa', 'Status', 'Observações'],
    regras: [
      'Aceita a planilha de gestão de frotas inteira: cadastro de veículos e máquinas, controle de OS, diário de bordo, revisões e a grade mensal de entregas do diário. Cada aba vai para o lugar certo pelas colunas.',
      'A frota é achada pelo número com ou sem prefixo ("F-04" = 4). OS, diário e revisões de frota que não está cadastrada (ex.: "Almoxarifado") voltam como erro.',
      'Nada é lançado duas vezes: OS pelo número, diário pela frota + data + km/horímetro inicial. Meses que já têm o resumo consolidado do diário são pulados.',
      'Quem já existe só é completado: OS aberta pode ser encerrada, revisão só avança para uma data mais nova, km/horímetro atual só aumenta e "Entregue" nunca volta para "Não entregue".',
    ],
    registro: ['registro', 'registros'],
  },
};
