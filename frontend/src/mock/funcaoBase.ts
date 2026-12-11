// Espelho de backend/.../service/FuncaoBase.java para o modo demonstração.
// Reduz o cargo à função base, sem nível ("Motorista SR" -> "Motorista").

export const NAO_INFORMADO = 'Não informado';

/** Funções combinadas: chave -> nome exibido. Troque por 'Motorista' para somar em Motorista. */
const FUNCOES_COMBINADAS: Record<string, string> = {
  'motorista operador': 'Motorista e Operador',
};

const NIVEIS = new Set(['sr', 'jr', 'pl', 'pleno', 'senior', 'junior', 'trainee', 'i', 'ii', 'iii', 'iv', '1', '2', '3', 'nivel']);
const CONECTORES = new Set(['e', 'de', 'da', 'do', 'das', 'dos']);
const NIVEL_NO_TEXTO = /(?<![\p{L}\p{N}])(sr|jr|pl|pleno|s[eê]nior|j[uú]nior|trainee|iv|i{1,3}|[123]|n[ií]vel)\.?(?![\p{L}\p{N}])/giu;

const limpar = (s: string | null | undefined) => (s ?? '').replace(/[\s   ]+/g, ' ').trim();
const semAcento = (s: string) => s.normalize('NFD').replace(/\p{M}+/gu, '');
const chaveDe = (s: string) =>
  semAcento(s).toLowerCase().split(/[^\p{L}\p{N}]+/u).filter((p) => p && !NIVEIS.has(p) && !CONECTORES.has(p)).join(' ');

export function semNivel(cargo: string | null | undefined): string {
  const limpo = limpar(cargo);
  if (!limpo || chaveDe(limpo) === 'nao informado') return NAO_INFORMADO;
  const sem = limpar(limpar(limpo.replace(NIVEL_NO_TEXTO, ' ').replace(/\(\s*\)/g, ' '))
    .replace(/^[\s\-–—/+&,.]+|[\s\-–—/+&,.]+$/g, ''));
  return chaveDe(sem) ? sem : limpo;
}

export function funcaoBase(cargo: string | null | undefined): { chave: string; nome: string } {
  const nome = semNivel(cargo);
  const chave = chaveDe(nome) || semAcento(nome).toLowerCase();
  const apelido = FUNCOES_COMBINADAS[chave];
  return apelido ? { chave: chaveDe(apelido), nome: apelido } : { chave, nome };
}

/** Agrupa pela função; o nome é a grafia mais frequente (empate: mais acentos, depois alfabética). */
export function agruparPorFuncao<T>(itens: T[], cargo: (t: T) => string | null | undefined): { nome: string; itens: T[] }[] {
  const grupos = new Map<string, { itens: T[]; grafias: Map<string, number> }>();
  itens.forEach((t) => {
    const f = funcaoBase(cargo(t));
    const g = grupos.get(f.chave) ?? { itens: [] as T[], grafias: new Map<string, number>() };
    g.itens.push(t); g.grafias.set(f.nome, (g.grafias.get(f.nome) ?? 0) + 1);
    grupos.set(f.chave, g);
  });
  const acentos = (s: string) => (s.match(/[^\x00-\x7F]/g) ?? []).length;
  return [...grupos.values()].map((g) => ({
    nome: [...g.grafias].sort((a, b) => b[1] - a[1] || acentos(b[0]) - acentos(a[0]) || a[0].localeCompare(b[0]))[0][0],
    itens: g.itens,
  }));
}
