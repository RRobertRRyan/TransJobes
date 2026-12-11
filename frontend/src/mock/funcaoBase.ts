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

// Windows-1252: bytes 0x80–0x9F que não são Latin-1 (os demais caracteres até U+00FF valem o próprio byte)
const CP1252: Record<string, number> = Object.fromEntries([
  [0x20ac, 0x80], [0x201a, 0x82], [0x0192, 0x83], [0x201e, 0x84], [0x2026, 0x85], [0x2020, 0x86], [0x2021, 0x87],
  [0x02c6, 0x88], [0x2030, 0x89], [0x0160, 0x8a], [0x2039, 0x8b], [0x0152, 0x8c], [0x017d, 0x8e], [0x2018, 0x91],
  [0x2019, 0x92], [0x201c, 0x93], [0x201d, 0x94], [0x2022, 0x95], [0x2013, 0x96], [0x2014, 0x97], [0x02dc, 0x98],
  [0x2122, 0x99], [0x0161, 0x9a], [0x203a, 0x9b], [0x0153, 0x9c], [0x017e, 0x9e], [0x0178, 0x9f],
].map(([c, b]) => [String.fromCharCode(c), b]));
const MOJIBAKE = /[\u00C3\u00C2][\u0080-\u00BF\u0152\u0153\u0160\u0161\u0178\u017D\u017E\u0192\u02C6\u02DC\u2013-\u2122]/;

/** Desfaz acentos corrompidos por dupla conversão ("NÃƒÂ£o" -> "Não"), como FuncaoBase.consertarAcentos. */
export function consertarAcentos(s: string): string {
  let atual = s;
  for (let i = 0; i < 3 && MOJIBAKE.test(atual); i++) {
    const bytes: number[] = [];
    for (const ch of atual) {
      const c = ch.charCodeAt(0);
      const b = CP1252[ch] ?? (c <= 0xff && (c < 0x80 || c > 0x9f) ? c : -1);
      if (b < 0) return atual;
      bytes.push(b);
    }
    try { atual = new TextDecoder('utf-8', { fatal: true }).decode(new Uint8Array(bytes)); } catch { return atual; }
  }
  return atual;
}

const limpar = (s: string | null | undefined) => consertarAcentos(s ?? '').replace(/[\s\u00A0\u2007\u202F]+/g, ' ').trim();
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
