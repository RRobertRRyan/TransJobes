"""
Converte o "BOOK DE EPIS - RUMO x TRANSJOBES.xlsx" (aba "query (34)") em epis.json.

ALTERNATIVA: o sistema já lê a planilha .xlsx direto em Estoque de EPIs > "Importar Book Rumo"
(LeitorBookRumo.java). Use este script só para conferir os dados antes ou gerar o epis.json à parte.
As regras daqui e do LeitorBookRumo.java precisam continuar IGUAIS (os testes cobrem os mesmos casos).

NÃO versione o epis.json nem o .xlsx: o book é documento interno da Rumo e o repositório é público
(ambos estão no .gitignore).

Uso:
    pip install openpyxl
    python scripts/book-epis/converter_book.py "C:/caminho/BOOK DE EPIS - RUMO x TRANSJOBES.xlsx" [saida.json]

Saída: epis.json (padrão: ao lado do .xlsx) + relatório no terminal.
Testes: python -m unittest discover -s scripts/book-epis
"""
from __future__ import annotations

import json
import re
import sys
from collections import defaultdict
from datetime import date, datetime, timedelta
from pathlib import Path

ABA = "query (34)"

# Cabeçalhos da planilha (comparados sem acento/caixa/espaços) -> campo interno
COLUNAS = {
    "id": "id",
    "tipo": "tipo",
    "epi": "epi",
    "numerodoca": "ca",
    "nomenosap": "nomeSap",
    "fabricanteref": "fabricanteRef",
    "sapferrovia": "sapFerrovia",
    "validadeca": "validadeCa",
    "periodicidadedetrocadias": "periodicidadeTrocaDias",
}

# Grafias do mesmo tipo unificadas ("Membros Superiores" e "Membros superiores" -> uma só)
TIPOS = {
    "auditiva": "Auditiva",
    "bloqueioesinalizacao": "Bloqueio e sinalização",
    "cabeca": "Cabeça",
    "corpo": "Corpo",
    "emergencia": "Emergência",
    "ergonomia": "Ergonomia",
    "materialauxiliardeconsumo": "Material auxiliar/de consumo",
    "membrosinferiores": "Membros inferiores",
    "membrossuperiores": "Membros superiores",
    "olhoseface": "Olhos e face",
    "pele": "Pele",
    "queda": "Queda",
    "respiratoria": "Respiratória",
    "uniforme": "Uniforme",
}

SEM_VALOR = {"", "na", "n/a", "nan", "none", "-", "--", "emelaboracao"}
EXCEL_ZERO = date(1899, 12, 30)  # série 1 = 01/01/1900 (com o bug do 29/02/1900 do Excel)
# 01/01/2000 (série 36526) aparece só como marcador em itens sem CA: não é uma validade real
DATAS_MARCADOR = {date(2000, 1, 1)}


def chave(s: object) -> str:
    """Texto comparável: sem acento, minúsculo, só letras e números."""
    import unicodedata
    t = unicodedata.normalize("NFD", str(s or ""))
    t = "".join(c for c in t if unicodedata.category(c) != "Mn")
    return re.sub(r"[^a-z0-9]", "", t.lower())


SEM_CHAVES = {chave(x) for x in SEM_VALOR}


def texto(v: object) -> str | None:
    """Tira espaços extras e quebras de linha; NaN/NA/vazio -> None."""
    if v is None:
        return None
    if isinstance(v, float):
        if v != v:  # NaN
            return None
        if v.is_integer():  # célula numérica: 43580.0 -> "43580" (igual ao LeitorBookRumo.java)
            v = int(v)
    t = " ".join(str(v).split())
    return None if chave(t) in SEM_CHAVES else t


def lista_codigos(v: object) -> list[str]:
    """'15140/34598', '13801 - 21572', '32069 / 26098' -> ['15140', '34598']; NA/'Em elaboração' -> []."""
    t = texto(v)
    if not t:
        return []
    partes = re.split(r"\s*[/;,]\s*|\s+-\s+|\s+e\s+", t)
    vistos: list[str] = []
    for p in partes:
        p = p.strip()
        if p and texto(p) and re.fullmatch(r"[0-9A-Za-z.\-]+", p) and p not in vistos:
            vistos.append(p)
    return vistos


def data_validade(v: object) -> str | None:
    """dd/MM/aaaa, série do Excel (número ou texto '45951'), datetime -> 'aaaa-mm-dd'; NA/inválida -> None."""
    if v is None:
        return None
    d: date | None = None
    if isinstance(v, datetime):
        d = v.date()
    elif isinstance(v, date):
        d = v
    elif isinstance(v, (int, float)) and not (isinstance(v, float) and v != v):
        d = EXCEL_ZERO + timedelta(days=int(v))
    else:
        t = texto(v)
        if not t:
            return None
        if re.fullmatch(r"\d{4,6}", t):
            d = EXCEL_ZERO + timedelta(days=int(t))
        else:
            m = re.fullmatch(r"(\d{1,2})[/.-](\d{1,2})[/.-](\d{4})", t)
            if m:
                try:
                    d = date(int(m.group(3)), int(m.group(2)), int(m.group(1)))
                except ValueError:
                    return None
            else:
                m = re.fullmatch(r"(\d{4})-(\d{2})-(\d{2})", t)
                if m:
                    try:
                        d = date(int(m.group(1)), int(m.group(2)), int(m.group(3)))
                    except ValueError:
                        return None
    if d is None or d in DATAS_MARCADOR or not (1990 <= d.year <= 2100):
        return None
    return d.isoformat()


def tipo_padrao(v: object) -> str:
    t = texto(v) or "Outros"
    return TIPOS.get(chave(t), t[:1].upper() + t[1:].lower())


def inteiro(v: object) -> int | None:
    try:
        n = int(float(str(v).replace(",", ".")))
        return n if n > 0 else None
    except (TypeError, ValueError):
        return None


def converter_linha(linha: dict) -> dict | None:
    """Uma linha da planilha (campos internos) -> item do epis.json; None se não tiver ID ou nome."""
    id_ = inteiro(linha.get("id"))
    epi = texto(linha.get("epi"))
    if not id_ or not epi:
        return None
    cas = lista_codigos(linha.get("ca"))
    return {
        "id": id_,
        "tipo": tipo_padrao(linha.get("tipo")),
        "epi": epi,
        "nomeSap": texto(linha.get("nomeSap")) or epi,
        "ca": cas[0] if cas else None,
        "cas": cas,
        "exigeCa": bool(cas),
        "validadeCa": data_validade(linha.get("validadeCa")) if cas else None,
        "sapFerrovia": lista_codigos(linha.get("sapFerrovia")),
        "fabricanteRef": texto(linha.get("fabricanteRef")),
        "periodicidadeTrocaDias": inteiro(linha.get("periodicidadeTrocaDias")),
        "codigoBarras": "",
    }


def ler_planilha(caminho: Path) -> list[dict]:
    try:
        import openpyxl
    except ImportError:
        sys.exit("Instale a dependência: pip install openpyxl")
    wb = openpyxl.load_workbook(caminho, read_only=True, data_only=True)  # data_only: nunca avalia fórmulas
    # a aba "query (34)" se tiver as colunas; senão a primeira aba que tiver (igual ao LeitorBookRumo.java)
    abas = ([wb[ABA]] if ABA in wb.sheetnames else []) + [w for w in wb.worksheets if w.title != ABA]
    obrigatorias = {"id": "ID", "epi": "EPI", "ca": "NÚMERO DO CA"}
    primeira_falta = None
    for ws in abas:
        linhas = ws.iter_rows(values_only=True)
        cab = [COLUNAS.get(chave(h)) for h in next(linhas, ())]
        faltando = [rotulo for campo, rotulo in obrigatorias.items() if campo not in cab]
        if not faltando:
            return [{c: v for c, v in zip(cab, r) if c} for r in linhas]
        primeira_falta = primeira_falta or faltando
    sys.exit("Esta planilha não parece ser o Book de EPIs: faltam as colunas " + ", ".join(primeira_falta or obrigatorias.values()))


def relatorio(itens: list[dict], descartadas: int, hoje: date) -> list[str]:
    por_ca: dict[str, set] = defaultdict(set)
    for i in itens:
        for ca in i["cas"]:
            por_ca[ca].add(i["validadeCa"])
    repetidos = {ca for ca, v in por_ca.items() if sum(1 for i in itens if ca in i["cas"]) > 1}
    divergentes = sorted(ca for ca, v in por_ca.items() if len(v) > 1)
    vencidos = sum(1 for i in itens if i["validadeCa"] and i["validadeCa"] < hoje.isoformat())
    sem_validade = sum(1 for i in itens if i["exigeCa"] and not i["validadeCa"])
    return [
        f"Itens convertidos: {len(itens)} (linhas descartadas sem ID/nome: {descartadas})",
        f"Com CA: {sum(1 for i in itens if i['exigeCa'])} · sem CA (NA): {sum(1 for i in itens if not i['exigeCa'])}",
        f"CA vencido em {hoje.strftime('%d/%m/%Y')}: {vencidos} · com CA mas sem validade: {sem_validade}",
        f"CAs usados em mais de um item (ex.: tamanhos): {len(repetidos)}",
        "CAs com validades DIFERENTES entre linhas: " + (", ".join(divergentes) if divergentes else "nenhum"),
    ]


def main(argv: list[str]) -> None:
    if len(argv) < 2:
        sys.exit(__doc__)
    origem = Path(argv[1])
    destino = Path(argv[2]) if len(argv) > 2 else origem.with_name("epis.json")
    brutas = ler_planilha(origem)
    itens, vistos = [], set()
    for b in brutas:
        item = converter_linha(b)
        if item and item["id"] not in vistos:
            vistos.add(item["id"])
            itens.append(item)
    itens.sort(key=lambda i: (i["tipo"], i["epi"].lower(), i["id"]))
    destino.write_text(json.dumps(itens, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Gerado: {destino}")
    for linha in relatorio(itens, len(brutas) - len(itens), date.today()):
        print("  " + linha)


if __name__ == "__main__":
    main(sys.argv)
