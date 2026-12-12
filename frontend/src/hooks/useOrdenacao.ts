import { useCallback, useMemo, useState } from 'react';

/** Como os valores de uma coluna são comparados. */
export type TipoOrdenacao = 'texto' | 'numero' | 'data';

export type DirecaoOrdenacao = 'asc' | 'desc';

export interface EstadoOrdenacao {
  chave: string;
  direcao: DirecaoOrdenacao;
}

export type ValorOrdenacao = string | number | Date | null | undefined;

/** Coluna ordenável: de onde vem o valor e como compará-lo. */
export interface ColunaOrdenavel<T> {
  chave: string;
  /** Valor usado na ordenação; sem ele, a propriedade {@code chave} da linha. */
  valor?: (linha: T) => ValorOrdenacao;
  /** Sem ele: 'numero' se a coluna é numérica, 'data' se os valores são datas ISO (aaaa-mm-dd), senão 'texto'. */
  tipo?: TipoOrdenacao;
  numerica?: boolean;
  /** false = cabeçalho sem ordenação. */
  ordenavel?: boolean;
}

const DATA_ISO = /^\d{4}-\d{2}-\d{2}(?:[T ][\d:.]+(?:Z|[+-]\d{2}:?\d{2})?)?$/;
const colador = new Intl.Collator('pt-BR', { sensitivity: 'base', numeric: true });

const vazio = (v: ValorOrdenacao) => v === null || v === undefined || v === '' || (typeof v === 'number' && Number.isNaN(v));

/** Data em milissegundos (Date, "aaaa-mm-dd" ou "aaaa-mm-ddThh:mm"); null se não for data. */
function tempo(v: ValorOrdenacao): number | null {
  if (v instanceof Date) return Number.isNaN(v.getTime()) ? null : v.getTime();
  if (typeof v === 'string' && DATA_ISO.test(v)) {
    // "aaaa-mm-dd" sem hora: meia-noite local (Date.parse trataria como UTC)
    const t = v.length === 10 ? new Date(`${v}T00:00:00`).getTime() : Date.parse(v);
    return Number.isNaN(t) ? null : t;
  }
  return null;
}

function numero(v: ValorOrdenacao): number | null {
  if (typeof v === 'number') return v;
  if (typeof v === 'string') {
    const n = Number(v.replace(/\s/g, '').replace(/\.(?=\d{3}(\D|$))/g, '').replace(',', '.'));
    return Number.isNaN(n) ? null : n;
  }
  return null;
}

/**
 * Compara dois valores não vazios pelo tipo da coluna (crescente). Datas por data real, números numericamente e
 * textos em ordem alfabética do português, sem diferenciar maiúsculas nem acentos ("Álvaro" junto de "alvaro").
 */
export function compararValores(a: ValorOrdenacao, b: ValorOrdenacao, tipo: TipoOrdenacao): number {
  if (tipo === 'data') {
    const ta = tempo(a), tb = tempo(b);
    if (ta !== null && tb !== null) return ta - tb;
  }
  if (tipo === 'numero') {
    const na = numero(a), nb = numero(b);
    if (na !== null && nb !== null) return na - nb;
  }
  return colador.compare(String(a), String(b));
}

/** Tipo declarado da coluna ou deduzido dos valores (datas ISO viram 'data'). */
export function tipoDaColuna<T>(col: ColunaOrdenavel<T>, valores: ValorOrdenacao[]): TipoOrdenacao {
  if (col.tipo) return col.tipo;
  if (col.numerica) return 'numero';
  const preenchidos = valores.filter((v) => !vazio(v));
  if (preenchidos.length && preenchidos.every((v) => typeof v === 'number')) return 'numero';
  if (preenchidos.length && preenchidos.every((v) => tempo(v) !== null)) return 'data';
  return 'texto';
}

/**
 * Ordena as linhas (sem alterar o array recebido). Vazios ficam sempre no fim, nas duas direções; o empate mantém a
 * ordem original (a da tela), porque o sort é estável.
 */
export function ordenarLinhas<T>(linhas: T[], col: ColunaOrdenavel<T>, direcao: DirecaoOrdenacao): T[] {
  const get = col.valor ?? ((l: T) => (l as Record<string, unknown>)[col.chave] as ValorOrdenacao);
  const valores = linhas.map(get);
  const tipo = tipoDaColuna(col, valores);
  const sinal = direcao === 'asc' ? 1 : -1;
  return linhas
    .map((linha, i) => ({ linha, v: valores[i] }))
    .sort((x, y) => {
      const vx = vazio(x.v), vy = vazio(y.v);
      if (vx || vy) return vx === vy ? 0 : vx ? 1 : -1;
      return sinal * compararValores(x.v, y.v, tipo);
    })
    .map((x) => x.linha);
}

/** Primeira direção ao clicar: datas e números do mais recente/maior; textos de A a Z. */
export function direcaoInicial<T>(col: ColunaOrdenavel<T>, linhas: T[]): DirecaoOrdenacao {
  const get = col.valor ?? ((l: T) => (l as Record<string, unknown>)[col.chave] as ValorOrdenacao);
  return tipoDaColuna(col, linhas.map(get)) === 'texto' ? 'asc' : 'desc';
}

/**
 * Ordenação por cabeçalho clicável: cada clique na mesma coluna alterna entre a primeira direção, a oposta e a ordem
 * padrão da tela (sem ordenação). Atua sobre as linhas recebidas, ou seja, sobre o que os filtros já deixaram.
 */
export function useOrdenacao<T>(linhas: T[], colunas: ColunaOrdenavel<T>[], inicial: EstadoOrdenacao | null = null) {
  const [ordem, setOrdem] = useState<EstadoOrdenacao | null>(inicial);

  const ordenadas = useMemo(() => {
    if (!ordem) return linhas;
    const col = colunas.find((c) => c.chave === ordem.chave);
    return col && col.ordenavel !== false ? ordenarLinhas(linhas, col, ordem.direcao) : linhas;
  }, [linhas, colunas, ordem]);

  /** Clique no cabeçalho: 1ª direção → oposta → padrão. */
  const alternar = useCallback((chave: string) => {
    const col = colunas.find((c) => c.chave === chave);
    if (!col || col.ordenavel === false) return;
    setOrdem((o) => {
      const primeira = direcaoInicial(col, linhas);
      if (o?.chave !== chave) return { chave, direcao: primeira };
      return o.direcao === primeira ? { chave, direcao: primeira === 'asc' ? 'desc' : 'asc' } : null;
    });
  }, [colunas, linhas]);

  /** Escolha direta (seletor do celular); null = ordem padrão. */
  const definir = useCallback((chave: string | null, direcao?: DirecaoOrdenacao) => {
    if (!chave) { setOrdem(null); return; }
    const col = colunas.find((c) => c.chave === chave);
    if (!col) return;
    setOrdem({ chave, direcao: direcao ?? direcaoInicial(col, linhas) });
  }, [colunas, linhas]);

  return { ordenadas, ordem, alternar, definir };
}
