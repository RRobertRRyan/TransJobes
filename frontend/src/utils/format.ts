const brl = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });
const brlCompacto = new Intl.NumberFormat('pt-BR', {
  style: 'currency', currency: 'BRL', notation: 'compact', maximumFractionDigits: 1,
});
const num = new Intl.NumberFormat('pt-BR');

export const moeda = (v: number | null | undefined) => brl.format(v ?? 0);
export const moedaCurta = (v: number | null | undefined) => brlCompacto.format(v ?? 0);
export const numero = (v: number | null | undefined) => num.format(v ?? 0);

/** "2026-03-16" -> "16/03/2026" (sem conversão de fuso). */
export const data = (iso: string | null | undefined) => {
  if (!iso) return '—';
  const [a, m, d] = iso.slice(0, 10).split('-');
  return `${d}/${m}/${a}`;
};

const MESES = ['jan', 'fev', 'mar', 'abr', 'mai', 'jun', 'jul', 'ago', 'set', 'out', 'nov', 'dez'];
/** "2026-03" -> "mar/26" */
export const mesCurto = (ym: string) => {
  const [a, m] = ym.split('-');
  return `${MESES[Number(m) - 1]}/${a.slice(2)}`;
};

const MESES_EXTENSO = ['janeiro', 'fevereiro', 'março', 'abril', 'maio', 'junho', 'julho', 'agosto', 'setembro', 'outubro', 'novembro', 'dezembro'];
/** "2026-11" -> "novembro/2026"; valor fora do formato yyyy-MM volta como veio. */
export const mesExtenso = (ym: string) => {
  const [a, m] = ym.split('-').map(Number);
  return a && m >= 1 && m <= 12 ? `${MESES_EXTENSO[m - 1]}/${a}` : ym;
};
/** "2026-11" -> "2026-12" (virada de ano incluída). */
export const mesSeguinte = (ym: string) => {
  const [a, m] = ym.split('-').map(Number);
  return m === 12 ? `${a + 1}-01` : `${a}-${String(m + 1).padStart(2, '0')}`;
};

export const hojeISO = () => new Date().toLocaleDateString('sv-SE');
export const isoMenosMeses = (meses: number) => {
  const d = new Date();
  d.setMonth(d.getMonth() - meses, 1);
  return d.toLocaleDateString('sv-SE');
};

export const iniciais = (nome: string) =>
  nome.split(' ').filter(Boolean).slice(0, 2).map((p) => p[0].toUpperCase()).join('');

/** Converte campos vazios ("") do formulário em null antes de enviar para a API. */
export function semVazios<T extends object>(obj: T): { [K in keyof T]: Exclude<T[K], ''> | null } {
  return Object.fromEntries(Object.entries(obj).map(([k, v]) => [k, v === '' ? null : v])) as never;
}

/** Formata km/horas: 12.345,6 km */
export const medida = (v: number | null | undefined, un: string) =>
  v == null ? '—' : `${new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 1 }).format(v)} ${un}`;
