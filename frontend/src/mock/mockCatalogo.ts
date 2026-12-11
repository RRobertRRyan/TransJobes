/**
 * MODO DEMONSTRAÇÃO — Book de EPIs (= CatalogoEpiService do backend).
 * Catálogo FICTÍCIO e pequeno: o book real da Rumo é documento interno e nunca entra no bundle do front-end
 * (no sistema real ele fica no banco, importado pelo epis.json).
 */
import type { CatalogoEpi } from '@/types/catalogo';

interface ItemM {
  id: number; tipo: string; epi: string; nomeSap: string; cas: string[]; validadeCa: string | null;
  sapFerrovia: string[]; fabricanteRef: string | null; periodicidadeTrocaDias: number | null; codigoBarras: string | null;
}
interface EpiLigado { id: number; codigo: string; descricao: string; ativo: boolean; codigoBarras?: string | null; catalogoId?: number | null }

// datas relativas a hoje para o demo sempre ter um CA válido, um vencendo e um vencido
const emDias = (d: number) => { const x = new Date(); x.setDate(x.getDate() + d); return x.toLocaleDateString('sv-SE'); };

const ITENS: ItemM[] = [
  { id: 9001, tipo: 'Auditiva', epi: 'Protetor auricular tipo concha (exemplo)', nomeSap: 'PROTETOR AURIC TP CONCH DEMO/100',
    cas: ['90001'], validadeCa: emDias(900), sapFerrovia: ['900100'], fabricanteRef: 'FABRICANTE DEMO: 100',
    periodicidadeTrocaDias: 720, codigoBarras: '7890000000017' },
  { id: 9002, tipo: 'Membros superiores', epi: 'Luva de vaqueta tam M (exemplo)', nomeSap: 'LUVA VAQUETA DEMO M',
    cas: ['90002', '90003'], validadeCa: emDias(45), sapFerrovia: ['900200', '900299'], fabricanteRef: null,
    periodicidadeTrocaDias: 30, codigoBarras: null },
  { id: 9003, tipo: 'Membros superiores', epi: 'Luva de vaqueta tam G (exemplo)', nomeSap: 'LUVA VAQUETA DEMO G',
    cas: ['90002', '90003'], validadeCa: emDias(45), sapFerrovia: ['900201'], fabricanteRef: null,
    periodicidadeTrocaDias: 30, codigoBarras: null },
  { id: 9004, tipo: 'Olhos e face', epi: 'Óculos de segurança incolor (exemplo)', nomeSap: 'OCULOS SEG INCOLOR DEMO',
    cas: ['90004'], validadeCa: emDias(-20), sapFerrovia: ['900300'], fabricanteRef: 'FABRICANTE DEMO: OC-1',
    periodicidadeTrocaDias: 90, codigoBarras: '7890000000024' },
  { id: 9005, tipo: 'Membros inferiores', epi: 'Botina de segurança bico composite 42 (exemplo)', nomeSap: 'BOTINA SEG COMPOSITE DEMO 42',
    cas: ['90005'], validadeCa: emDias(400), sapFerrovia: ['900400'], fabricanteRef: null, periodicidadeTrocaDias: 180, codigoBarras: null },
  { id: 9006, tipo: 'Uniforme', epi: 'Calça operacional 44 (exemplo)', nomeSap: 'CALCA OPERACIONAL DEMO 44',
    cas: [], validadeCa: null, sapFerrovia: ['900500'], fabricanteRef: null, periodicidadeTrocaDias: null, codigoBarras: null },
];

const norm = (s: string) => s.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[^a-z0-9]/g, '');
const CODIGO = /^[0-9A-Za-z._/-]{3,64}$/;

interface Ctx {
  regra: (msg: string) => Error;
  naoEncontrado: (r: string, id: unknown) => Error;
  hoje: () => string;
  epis: () => EpiLigado[];
}

let ctxAtual: Ctx | null = null;

function resposta(i: ItemM, ctx: Ctx): CatalogoEpi {
  return {
    id: i.id, tipo: i.tipo, epi: i.epi, nomeSap: i.nomeSap, ca: i.cas[0] ?? null, cas: i.cas, exigeCa: i.cas.length > 0,
    validadeCa: i.validadeCa, caVencido: !!i.validadeCa && i.validadeCa < ctx.hoje(), sapFerrovia: i.sapFerrovia,
    fabricanteRef: i.fabricanteRef, periodicidadeTrocaDias: i.periodicidadeTrocaDias, codigoBarras: i.codigoBarras,
    estoque: ctx.epis().filter((e) => e.ativo && e.catalogoId === i.id).map((e) => ({ id: e.id, codigo: e.codigo, descricao: e.descricao })),
  };
}

/** Mesma relevância do backend: código de barras > CA > SAP > palavras > início de CA/SAP. */
function peso(i: ItemM, exato: string, n: string, palavras: string[]) {
  if (i.codigoBarras && i.codigoBarras.toLowerCase() === exato.replace(/\s+/g, '').toLowerCase()) return 0;
  if (i.cas.some((c) => norm(c) === n)) return 1;
  if (i.sapFerrovia.some((s) => norm(s) === n)) return 2;
  const texto = norm(`${i.epi} ${i.nomeSap} ${i.tipo} ${i.fabricanteRef ?? ''}`);
  if (palavras.length && palavras.every((p) => texto.includes(p))) return 3;
  if (n.length >= 3 && [...i.cas, ...i.sapFerrovia].some((c) => norm(c).startsWith(n))) return 4;
  return -1;
}

export function normalizarCodigoBarras(s: unknown, regra: (m: string) => Error): string | null {
  if (s == null) return null;
  const cb = String(s).replace(/\s+/g, '');
  if (!cb) return null;
  if (!CODIGO.test(cb)) throw regra('Código de barras inválido: use de 3 a 64 letras, números ou . _ / -');
  return cb;
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Handler = (m: RegExpMatchArray, p: URLSearchParams, body: any) => unknown;

export function criarRotasCatalogo(ctx: Ctx): [string, RegExp, Handler][] {
  ctxAtual = ctx;
  const obter = (id: number) => { const i = ITENS.find((x) => x.id === id); if (!i) throw ctx.naoEncontrado('Item do Book Rumo', id); return i; };
  return [
    ['get', /^\/catalogo-epis$/, (_m, p) => {
      const t = (p.get('busca') ?? '').trim();
      if (t.length < 2) return [];
      const n = norm(t); const palavras = t.split(/\s+/).map(norm).filter(Boolean);
      return ITENS.map((i) => ({ i, w: peso(i, t, n, palavras) })).filter((x) => x.w >= 0)
        .sort((a, b) => a.w - b.w || Number(!!a.i.validadeCa && a.i.validadeCa < ctx.hoje()) - Number(!!b.i.validadeCa && b.i.validadeCa < ctx.hoje())
          || a.i.epi.localeCompare(b.i.epi, 'pt-BR'))
        .slice(0, 20).map((x) => resposta(x.i, ctx));
    }],
    ['get', /^\/catalogo-epis\/resumo$/, () => ({ itens: ITENS.length, comCodigoBarras: ITENS.filter((i) => i.codigoBarras).length })],
    ['post', /^\/catalogo-epis\/importar$/, () => {
      throw ctx.regra('A importação do Book Rumo grava no banco de dados e não está disponível no modo demonstração.');
    }],
    ['put', /^\/catalogo-epis\/(\d+)\/codigo-barras$/, (m, _p, b) => {
      const i = obter(+m[1]);
      const cb = normalizarCodigoBarras(b?.codigoBarras, ctx.regra);
      if (cb) {
        const outro = ITENS.find((x) => x.codigoBarras === cb && x.id !== i.id);
        if (outro) throw ctx.regra(`Código de barras já usado no item do book: ${outro.epi}`);
      }
      i.codigoBarras = cb;
      return resposta(i, ctx);
    }],
  ];
}

/** = EpiService.aplicarCodigoBarras: null mantém; "" / 0 removem; código único e coerente com o book. */
// eslint-disable-next-line @typescript-eslint/no-explicit-any
export function codigoBarrasDoEpi(b: any, atual: EpiLigado | undefined, id: number, epis: EpiLigado[]) {
  const ctx = ctxAtual!;
  let catalogoId = atual?.catalogoId ?? null;
  if (b.catalogoId != null) {
    if (Number(b.catalogoId) === 0) catalogoId = null;
    else {
      if (!ITENS.some((i) => i.id === Number(b.catalogoId))) throw ctx.regra(`Item do Book Rumo ${b.catalogoId} não encontrado`);
      catalogoId = Number(b.catalogoId);
    }
  }
  const codigoBarras = b.codigoBarras != null ? normalizarCodigoBarras(b.codigoBarras, ctx.regra) : atual?.codigoBarras ?? null;
  if (codigoBarras) {
    const outro = epis.find((e) => e.id !== id && e.codigoBarras === codigoBarras);
    if (outro) throw ctx.regra(`Código de barras já usado no EPI: ${outro.descricao} (código ${outro.codigo})`);
    const doBook = ITENS.find((i) => i.codigoBarras === codigoBarras);
    if (doBook && doBook.id !== catalogoId)
      throw ctx.regra(`Este código de barras é do item do Book Rumo "${doBook.epi}". Selecione esse item no catálogo para vincular.`);
    if (!doBook && catalogoId != null) { const c = ITENS.find((i) => i.id === catalogoId); if (c && !c.codigoBarras) c.codigoBarras = codigoBarras; }
  }
  return { codigoBarras, catalogoId };
}
