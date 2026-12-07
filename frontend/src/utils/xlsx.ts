/**
 * Exportação para Excel (.xlsx) sem dependências: monta o pacote OpenXML (SpreadsheetML) e o compacta em ZIP.
 *
 * Cada célula sai com o tipo certo, para o Excel somar/filtrar/ordenar sem conversão:
 *  - número                          → número (moeda "R$" quando o cabeçalho fala de valor/custo/preço/total)
 *  - "aaaa-mm-dd" ou "dd/mm/aaaa"    → data (dd/mm/aaaa); "aaaa-mm-ddThh:mm" → data e hora
 *  - boolean                         → "Sim"/"Não"
 *  - demais                          → texto
 * A planilha tem cabeçalho destacado, primeira linha congelada, filtro automático e largura de colunas ajustada.
 */

export interface OpcoesXlsx {
  /** Nome da aba (máx. 31 caracteres). */
  aba?: string;
  /** Cabeçalhos que devem ser formatados como moeda, além da detecção automática. */
  moeda?: string[];
}

type Celula = { t: 'vazio' } | { t: 'texto'; v: string } | { t: 'num'; v: number; estilo: number };

// índices em cellXfs (styles.xml)
const E = { padrao: 0, cabecalho: 1, moeda: 2, data: 3, dataHora: 4, decimal: 5, inteiro: 6 } as const; // inteiro sem separador de milhar (ano, nº de OS, quantidades)
const RE_MOEDA = /valor|custo|pre[cç]o|total|combust[ií]vel|\(r\$\)/i;
const RE_ISO = /^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2}))?)?/;
const RE_BR = /^(\d{2})\/(\d{2})\/(\d{4})$/;

/** Gera e baixa o arquivo `nome.xlsx`. */
export function exportarXlsx(nome: string, linhas: Record<string, unknown>[], opcoes: OpcoesXlsx = {}) {
  if (!linhas.length) return;
  const blob = gerarXlsx(linhas, opcoes);
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = `${nome}-${new Date().toISOString().slice(0, 10)}.xlsx`;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}

export function gerarXlsx(linhas: Record<string, unknown>[], opcoes: OpcoesXlsx = {}): Blob {
  const cab = Object.keys(linhas[0]);
  const moedaExtra = new Set(opcoes.moeda ?? []);
  const corpo = linhas.map((l) => cab.map((c) => celula(l[c], RE_MOEDA.test(c) || moedaExtra.has(c))));
  const aba = nomeAba(opcoes.aba ?? 'Dados');

  const larguras = cab.map((c, j) => {
    const maior = corpo.reduce((m, l) => Math.max(m, larguraTexto(l[j])), c.length + 2);
    return Math.min(60, Math.max(9, maior + 2));
  });
  const ultima = `${coluna(cab.length - 1)}${linhas.length + 1}`;

  const linhaXml = (cels: Celula[], r: number) => `<row r="${r}">${cels.map((c, j) => celulaXml(c, `${coluna(j)}${r}`)).join('')}</row>`;
  const sheet = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<dimension ref="A1:${ultima}"/>
<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>
<sheetFormatPr defaultRowHeight="15"/>
<cols>${larguras.map((w, j) => `<col min="${j + 1}" max="${j + 1}" width="${w}" customWidth="1"/>`).join('')}</cols>
<sheetData>
<row r="1" ht="22" customHeight="1">${cab.map((c, j) => `<c r="${coluna(j)}1" t="inlineStr" s="${E.cabecalho}"><is><t>${xml(c)}</t></is></c>`).join('')}</row>
${corpo.map((l, i) => linhaXml(l, i + 2)).join('\n')}
</sheetData>
<autoFilter ref="A1:${ultima}"/>
<pageMargins left="0.5" right="0.5" top="0.6" bottom="0.6" header="0.3" footer="0.3"/>
<pageSetup orientation="landscape" fitToWidth="1" fitToHeight="0"/>
</worksheet>`;

  const workbook = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<bookViews><workbookView/></bookViews>
<sheets><sheet name="${xml(aba)}" sheetId="1" r:id="rId1"/></sheets>
<definedNames><definedName name="_xlnm._FilterDatabase" localSheetId="0" hidden="1">'${xml(aba.replace(/'/g, "''"))}'!$A$1:$${coluna(cab.length - 1)}$${linhas.length + 1}</definedName></definedNames>
</workbook>`;

  const arquivos: [string, string][] = [
    ['[Content_Types].xml', `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
<Override PartName="/docProps/app.xml" ContentType="application/vnd.openxmlformats-officedocument.extended-properties+xml"/>
</Types>`],
    ['_rels/.rels', `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
<Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties" Target="docProps/app.xml"/>
</Relationships>`],
    ['docProps/core.xml', `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
<dc:title>${xml(aba)}</dc:title><dc:creator>ERP Transjobes</dc:creator>
<dcterms:created xsi:type="dcterms:W3CDTF">${new Date().toISOString().slice(0, 19)}Z</dcterms:created>
</cp:coreProperties>`],
    ['docProps/app.xml', `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/extended-properties"><Application>ERP Transjobes</Application></Properties>`],
    ['xl/workbook.xml', workbook],
    ['xl/_rels/workbook.xml.rels', `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>`],
    ['xl/styles.xml', ESTILOS],
    ['xl/worksheets/sheet1.xml', sheet],
  ];
  return new Blob([zip(arquivos)], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' });
}

// ------------------------------------------------------------------ células
function celula(v: unknown, ehMoeda: boolean): Celula {
  if (v == null || v === '') return { t: 'vazio' };
  if (typeof v === 'boolean') return { t: 'texto', v: v ? 'Sim' : 'Não' };
  if (typeof v === 'number') {
    if (!Number.isFinite(v)) return { t: 'vazio' };
    const n = Math.round(v * 1e6) / 1e6; // remove ruído de ponto flutuante (29.5999999 → 29.6)
    return { t: 'num', v: n, estilo: ehMoeda ? E.moeda : Number.isInteger(n) ? E.inteiro : E.decimal };
  }
  const s = String(v).trim();
  const iso = RE_ISO.exec(s);
  if (iso && (s.length === 10 || s.length >= 16)) {
    const [, a, m, d, h, mi, se] = iso;
    const dias = Date.UTC(+a, +m - 1, +d) / 864e5 + 25569;
    if (h != null && s.length >= 16) {
      // horário local (o backend envia LocalDateTime sem fuso; ISO com Z é convertido para o fuso do navegador)
      const dt = /[zZ]|[+-]\d{2}:?\d{2}$/.test(s) ? new Date(s) : null;
      const [hh, mm, ss] = dt ? [dt.getHours(), dt.getMinutes(), dt.getSeconds()] : [+h, +mi, +(se ?? 0)];
      const base = dt ? Date.UTC(dt.getFullYear(), dt.getMonth(), dt.getDate()) / 864e5 + 25569 : dias;
      return { t: 'num', v: base + (hh * 3600 + mm * 60 + ss) / 86400, estilo: E.dataHora };
    }
    return { t: 'num', v: dias, estilo: E.data };
  }
  const br = RE_BR.exec(s);
  if (br) return { t: 'num', v: Date.UTC(+br[3], +br[2] - 1, +br[1]) / 864e5 + 25569, estilo: E.data };
  return { t: 'texto', v: s };
}

function celulaXml(c: Celula, ref: string) {
  if (c.t === 'vazio') return '';
  if (c.t === 'num') return `<c r="${ref}" s="${c.estilo}"><v>${c.v}</v></c>`;
  return `<c r="${ref}" t="inlineStr"><is><t xml:space="preserve">${xml(c.v)}</t></is></c>`;
}

function larguraTexto(c: Celula) {
  if (c.t === 'vazio') return 0;
  if (c.t === 'texto') return Math.min(60, c.v.length);
  if (c.estilo === E.data) return 10;
  if (c.estilo === E.dataHora) return 16;
  return new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 2 }).format(c.v).length + (c.estilo === E.moeda ? 4 : 0);
}

const coluna = (j: number): string => (j < 26 ? String.fromCharCode(65 + j) : coluna(Math.floor(j / 26) - 1) + coluna(j % 26));
const nomeAba = (s: string) => s.replace(/[[\]:*?/\\]/g, ' ').slice(0, 31) || 'Dados';
// eslint-disable-next-line no-control-regex
const xml = (s: string) => s.replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/g, '')
  .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');

const ESTILOS = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<numFmts count="4">
<numFmt numFmtId="164" formatCode="&quot;R$&quot;\\ #,##0.00"/>
<numFmt numFmtId="165" formatCode="dd/mm/yyyy"/>
<numFmt numFmtId="166" formatCode="dd/mm/yyyy\\ hh:mm"/>
<numFmt numFmtId="167" formatCode="#,##0.00"/>
</numFmts>
<fonts count="2">
<font><sz val="11"/><color theme="1"/><name val="Calibri"/><family val="2"/></font>
<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/><family val="2"/></font>
</fonts>
<fills count="3">
<fill><patternFill patternType="none"/></fill>
<fill><patternFill patternType="gray125"/></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FF0B6B3A"/><bgColor indexed="64"/></patternFill></fill>
</fills>
<borders count="2">
<border><left/><right/><top/><bottom/><diagonal/></border>
<border><left/><right/><top/><bottom style="thin"><color rgb="FF064527"/></bottom><diagonal/></border>
</borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="7">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center"/></xf>
<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
<xf numFmtId="165" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1" applyAlignment="1"><alignment horizontal="center"/></xf>
<xf numFmtId="166" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1" applyAlignment="1"><alignment horizontal="center"/></xf>
<xf numFmtId="167" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
<xf numFmtId="1" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
</cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>`;

// ------------------------------------------------------------------ ZIP (sem compressão: "stored")
const TABELA_CRC = (() => {
  const t = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    t[n] = c >>> 0;
  }
  return t;
})();
function crc32(b: Uint8Array) {
  let c = 0xffffffff;
  for (let i = 0; i < b.length; i++) c = TABELA_CRC[(c ^ b[i]) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

function zip(arquivos: [string, string][]): Uint8Array<ArrayBuffer> {
  const enc = new TextEncoder();
  const agora = new Date();
  const hora = (agora.getHours() << 11) | (agora.getMinutes() << 5) | (agora.getSeconds() >> 1);
  const data = ((agora.getFullYear() - 1980) << 9) | ((agora.getMonth() + 1) << 5) | agora.getDate();
  const partes: Uint8Array[] = [];
  const central: Uint8Array[] = [];
  let pos = 0;

  for (const [nome, conteudo] of arquivos) {
    const n = enc.encode(nome);
    const d = enc.encode(conteudo);
    const crc = crc32(d);
    const local = new DataView(new ArrayBuffer(30));
    local.setUint32(0, 0x04034b50, true);
    local.setUint16(4, 20, true);
    local.setUint16(6, 0x0800, true); // nomes em UTF-8
    local.setUint16(8, 0, true);      // stored
    local.setUint16(10, hora, true);
    local.setUint16(12, data, true);
    local.setUint32(14, crc, true);
    local.setUint32(18, d.length, true);
    local.setUint32(22, d.length, true);
    local.setUint16(26, n.length, true);
    local.setUint16(28, 0, true);
    partes.push(new Uint8Array(local.buffer), n, d);

    const c = new DataView(new ArrayBuffer(46));
    c.setUint32(0, 0x02014b50, true);
    c.setUint16(4, 20, true);
    c.setUint16(6, 20, true);
    c.setUint16(8, 0x0800, true);
    c.setUint16(10, 0, true);
    c.setUint16(12, hora, true);
    c.setUint16(14, data, true);
    c.setUint32(16, crc, true);
    c.setUint32(20, d.length, true);
    c.setUint32(24, d.length, true);
    c.setUint16(28, n.length, true);
    c.setUint32(42, pos, true);
    central.push(new Uint8Array(c.buffer), n);
    pos += 30 + n.length + d.length;
  }
  const tamCentral = central.reduce((s, p) => s + p.length, 0);
  const fim = new DataView(new ArrayBuffer(22));
  fim.setUint32(0, 0x06054b50, true);
  fim.setUint16(8, arquivos.length, true);
  fim.setUint16(10, arquivos.length, true);
  fim.setUint32(12, tamCentral, true);
  fim.setUint32(16, pos, true);

  const tudo = [...partes, ...central, new Uint8Array(fim.buffer)];
  const out = new Uint8Array(tudo.reduce((s, p) => s + p.length, 0));
  let o = 0;
  for (const p of tudo) { out.set(p, o); o += p.length; }
  return out;
}
