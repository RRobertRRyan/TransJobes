/**
 * Números digitados à mão, no formato brasileiro ou não: "1.234,5", "1234,5", "1234.5", "12.345".
 * - vírgula e ponto juntos: o último é o separador decimal;
 * - só vírgula: decimal;
 * - só ponto: milhar se vier em grupos de 3 dígitos ("12.345", "1.234.567"), senão decimal ("45.5").
 * Vazio -> null; texto que não é número -> NaN (para a tela apontar o erro).
 */
export function lerNumeroBr(texto: string | null | undefined): number | null {
  const t = (texto ?? '').replace(/[\s R$]/g, '');
  if (!t) return null;
  if (!/^-?[\d.,]+$/.test(t)) return NaN;
  let normal: string;
  const virgula = t.lastIndexOf(','), ponto = t.lastIndexOf('.');
  if (virgula >= 0 && ponto >= 0) {
    const dec = virgula > ponto ? ',' : '.';
    const mil = dec === ',' ? '.' : ',';
    normal = t.split(mil).join('').replace(dec, '.');
  } else if (virgula >= 0) {
    normal = t.replace(/\./g, '').replace(',', '.');
  } else if (ponto >= 0 && /^-?\d{1,3}(\.\d{3})+$/.test(t)) {
    normal = t.replace(/\./g, '');
  } else {
    normal = t;
  }
  if ((normal.match(/[.,]/g) ?? []).length > 1) return NaN;
  const n = Number(normal);
  return Number.isFinite(n) ? n : NaN;
}

const fmt = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 2 });
const fmtMoeda = new Intl.NumberFormat('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

/** Número no formato que {@link lerNumeroBr} lê de volta igual ("12.345,5"). */
export const escreverNumeroBr = (n: number | null | undefined, moeda = false) =>
  n == null || Number.isNaN(n) ? '' : (moeda ? fmtMoeda : fmt).format(n);

/** Reescreve o texto no formato brasileiro ao sair do campo (mostra como foi entendido). */
export function normalizarTextoBr(texto: string, moeda = false): string {
  const n = lerNumeroBr(texto);
  return n == null || Number.isNaN(n) ? texto.trim() : escreverNumeroBr(n, moeda);
}
