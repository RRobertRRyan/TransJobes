package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.CatalogoEpiDTO.Importado;
import br.com.transjobes.epi.exception.RegraNegocioException;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lê a planilha original "BOOK DE EPIS - RUMO x TRANSJOBES.xlsx" e converte cada linha no mesmo formato do
 * epis.json ({@link Importado}).
 *
 * <p><b>Espelho de scripts/book-epis/converter_book.py</b>: as regras de colunas, textos, CAs, SAP, validade e
 * tipos precisam continuar IGUAIS nos dois (os testes dos dois lados cobrem os mesmos casos).
 *
 * <p>Segurança: tipo real conferido pelos bytes (PK), limites de zip bomb do POI (LeitorPlanilha) e fórmulas
 * nunca executadas (só o valor salvo na célula).
 */
public final class LeitorBookRumo {

    private LeitorBookRumo() {}

    /** Aba exportada do SharePoint da Rumo; se não existir, vale a primeira aba com as colunas do book. */
    public static final String ABA_PADRAO = "query (34)";

    /** Cabeçalho do book (comparado sem acento/caixa/espaços, ver {@link #chave}) -> campo do epis.json. */
    static final Map<String, String> COLUNAS = Map.of(
            "id", "id",
            "tipo", "tipo",
            "epi", "epi",
            "numerodoca", "ca",
            "nomenosap", "nomeSap",
            "fabricanteref", "fabricanteRef",
            "sapferrovia", "sapFerrovia",
            "validadeca", "validadeCa",
            "periodicidadedetrocadias", "periodicidadeTrocaDias");

    /** Colunas sem as quais a planilha não é o book (nome exibido na mensagem de erro). */
    static final Map<String, String> OBRIGATORIAS = new LinkedHashMap<>();
    static {
        OBRIGATORIAS.put("id", "ID");
        OBRIGATORIAS.put("epi", "EPI");
        OBRIGATORIAS.put("ca", "NÚMERO DO CA");
    }

    /** Grafias do mesmo tipo unificadas ("Membros Superiores" e "Membros superiores" -> uma só). */
    static final Map<String, String> TIPOS = Map.ofEntries(
            Map.entry("auditiva", "Auditiva"),
            Map.entry("bloqueioesinalizacao", "Bloqueio e sinalização"),
            Map.entry("cabeca", "Cabeça"),
            Map.entry("corpo", "Corpo"),
            Map.entry("emergencia", "Emergência"),
            Map.entry("ergonomia", "Ergonomia"),
            Map.entry("materialauxiliardeconsumo", "Material auxiliar/de consumo"),
            Map.entry("membrosinferiores", "Membros inferiores"),
            Map.entry("membrossuperiores", "Membros superiores"),
            Map.entry("olhoseface", "Olhos e face"),
            Map.entry("pele", "Pele"),
            Map.entry("queda", "Queda"),
            Map.entry("respiratoria", "Respiratória"),
            Map.entry("uniforme", "Uniforme"));

    /** Valores que significam "sem valor" no book (comparados com {@link #chave}): vazio, NA, N/A, NaN, "Em elaboração"... */
    static final Set<String> SEM_VALOR = Set.of("", "na", "nan", "none", "emelaboracao");

    private static final LocalDate EXCEL_ZERO = LocalDate.of(1899, 12, 30); // série 1 = 01/01/1900
    /** 01/01/2000 (série 36526) aparece só como marcador em itens sem CA: não é uma validade real. */
    private static final LocalDate DATA_MARCADOR = LocalDate.of(2000, 1, 1);
    /** Espaços Unicode (inclusive o não separável U+00A0, comum em texto copiado do SharePoint) viram um espaço só. */
    private static final Pattern ESPACOS = Pattern.compile("[\\s\\u00A0\\u2007\\u202F\\uFEFF]+");
    /** Separadores de vários códigos na mesma célula (o texto já chega com os espaços limpos). */
    private static final Pattern SEPARADORES = Pattern.compile(" *[/;,] *| +- +| +e +");
    private static final Pattern CODIGO = Pattern.compile("[0-9A-Za-z.\\-]+");
    private static final Pattern SERIE = Pattern.compile("\\d{4,6}");
    private static final Pattern DATA_BR = Pattern.compile("(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4})");
    private static final Pattern DATA_ISO = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})");

    /** Resultado da leitura: itens (sem IDs repetidos), aba usada e linhas descartadas (sem ID/nome ou ID repetido). */
    public record Leitura(List<Importado> itens, String aba, int descartadas, List<String> avisos) {}

    // ================================================================== leitura do arquivo

    public static Leitura ler(String nomeArquivo, byte[] bytes, long maxBytes, int maxLinhas) {
        String nome = nomeArquivo == null ? "arquivo.xlsx" : nomeArquivo;
        if (!nome.toLowerCase(Locale.ROOT).trim().endsWith(".xlsx"))
            throw new RegraNegocioException("Envie a planilha .xlsx do Book de EPIs.");
        LeitorPlanilha.validarArquivo(nome, bytes, maxBytes); // tipo real (PK), .xls antigo/senha, tamanho
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet aba = escolherAba(wb);
            List<List<Object>> linhas = LeitorPlanilha.linhasDaAba(aba, maxLinhas + 1);
            if (linhas.isEmpty()) throw new RegraNegocioException("A aba \"" + aba.getSheetName() + "\" está vazia.");
            if (linhas.get(linhas.size() - 1) == null)
                throw new RegraNegocioException("A planilha passa do limite de " + maxLinhas + " linhas.");
            return converter(aba.getSheetName(), linhas);
        } catch (RegraNegocioException e) {
            throw e;
        } catch (Exception | OutOfMemoryError e) {
            throw new RegraNegocioException("Não foi possível ler a planilha: arquivo .xlsx inválido, corrompido ou fora dos limites de segurança.");
        }
    }

    /** A aba "query (34)" se tiver as colunas; senão a primeira que tiver. Nenhuma: erro com as colunas que faltam. */
    private static Sheet escolherAba(Workbook wb) {
        if (wb.getNumberOfSheets() == 0) throw new RegraNegocioException("A planilha não tem abas.");
        List<Sheet> ordem = new ArrayList<>();
        Sheet padrao = wb.getSheet(ABA_PADRAO);
        if (padrao != null) ordem.add(padrao);
        for (int i = 0; i < wb.getNumberOfSheets(); i++) if (wb.getSheetAt(i) != padrao) ordem.add(wb.getSheetAt(i));
        Set<String> faltandoNaPrimeira = null;
        for (Sheet s : ordem) {
            List<List<Object>> topo = LeitorPlanilha.linhasDaAba(s, 1);
            Set<String> faltando = topo.isEmpty() || topo.get(0) == null ? new LinkedHashSet<>(OBRIGATORIAS.values())
                    : faltando(mapaCabecalho(topo.get(0)));
            if (faltando.isEmpty()) return s;
            if (faltandoNaPrimeira == null) faltandoNaPrimeira = faltando;
        }
        throw new RegraNegocioException("Esta planilha não parece ser o Book de EPIs: faltam as colunas "
                + String.join(", ", faltandoNaPrimeira) + " (a primeira linha da aba deve ser o cabeçalho do book).");
    }

    /** Linha de cabeçalho -> posição de cada campo (a posição 0 da lista é o número da linha). */
    static Map<String, Integer> mapaCabecalho(List<Object> cabecalho) {
        Map<String, Integer> mapa = new HashMap<>();
        for (int i = 1; i < cabecalho.size(); i++) {
            String campo = COLUNAS.get(chave(cabecalho.get(i)));
            if (campo != null) mapa.putIfAbsent(campo, i);
        }
        return mapa;
    }

    private static Set<String> faltando(Map<String, Integer> mapa) {
        Set<String> f = new LinkedHashSet<>();
        OBRIGATORIAS.forEach((campo, rotulo) -> { if (!mapa.containsKey(campo)) f.add(rotulo); });
        return f;
    }

    static Leitura converter(String aba, List<List<Object>> linhas) {
        Map<String, Integer> col = mapaCabecalho(linhas.get(0));
        List<Importado> itens = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        List<String> avisos = new ArrayList<>();
        int descartadas = 0;
        for (List<Object> l : linhas.subList(1, linhas.size())) {
            if (l == null) continue;
            Map<String, Object> campos = new HashMap<>();
            col.forEach((campo, pos) -> campos.put(campo, pos < l.size() ? l.get(pos) : null));
            Importado item = converterLinha(campos);
            if (item == null) { descartadas++; continue; }
            if (!ids.add(item.id())) {
                descartadas++;
                if (avisos.size() < 20) avisos.add("Linha " + l.get(0) + ": ID " + item.id() + " repetido na planilha — mantida a primeira ocorrência");
                continue;
            }
            itens.add(item);
        }
        if (itens.isEmpty()) throw new RegraNegocioException("A aba \"" + aba + "\" não tem nenhum item com ID e nome do EPI.");
        return new Leitura(itens, aba, descartadas, avisos);
    }

    // ================================================================== regras (iguais às do converter_book.py)

    /** Uma linha (campos do epis.json) -> item; null se não tiver ID ou nome do EPI. */
    static Importado converterLinha(Map<String, Object> linha) {
        Integer id = inteiro(linha.get("id"));
        String epi = texto(linha.get("epi"));
        if (id == null || epi == null) return null;
        List<String> cas = listaCodigos(linha.get("ca"));
        String nomeSap = texto(linha.get("nomeSap"));
        LocalDate validade = cas.isEmpty() ? null : dataValidade(linha.get("validadeCa"));
        return new Importado(id.longValue(), tipoPadrao(linha.get("tipo")), epi, nomeSap != null ? nomeSap : epi,
                cas.isEmpty() ? null : cas.get(0), cas, !cas.isEmpty(), validade == null ? null : validade.toString(),
                listaCodigos(linha.get("sapFerrovia")), texto(linha.get("fabricanteRef")),
                inteiro(linha.get("periodicidadeTrocaDias")), "");
    }

    /** Texto comparável: sem acento, minúsculo, só letras e números. */
    static String chave(Object v) {
        if (v == null) return "";
        String t = Normalizer.normalize(String.valueOf(v), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return t.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    public static String limparEspacos(String s) {
        return s == null ? null : ESPACOS.matcher(s).replaceAll(" ").strip();
    }

    /** Tira espaços extras e quebras de linha; vazio/NA/N/A/NaN/"Em elaboração" -> null. Número inteiro sem ",0". */
    static String texto(Object v) {
        if (v == null || v instanceof LeitorPlanilha.ErroCelula) return null;
        String bruto;
        if (v instanceof Double d) {
            if (d.isNaN()) return null;
            bruto = d == Math.rint(d) && Math.abs(d) < 1e15 ? String.valueOf(d.longValue()) : String.valueOf(d);
        } else bruto = String.valueOf(v);
        String t = limparEspacos(bruto);
        return SEM_VALOR.contains(chave(t)) ? null : t;
    }

    /** "15140/34598", "13801 - 21572", "32069 / 26098" -> lista sem repetição; NA / "Em elaboração" -> vazia. */
    static List<String> listaCodigos(Object v) {
        String t = texto(v);
        if (t == null) return List.of();
        List<String> out = new ArrayList<>();
        for (String p : SEPARADORES.split(t)) {
            String s = p.trim();
            if (!s.isEmpty() && texto(s) != null && CODIGO.matcher(s).matches() && !out.contains(s)) out.add(s);
        }
        return out;
    }

    /** dd/MM/aaaa, data do Excel, série do Excel (número ou texto "45951"), aaaa-mm-dd -> data; NA/inválida -> null. */
    static LocalDate dataValidade(Object v) {
        if (v == null) return null;
        LocalDate d = null;
        try {
            if (v instanceof LocalDateTime dt) d = dt.toLocalDate();
            else if (v instanceof LocalDate ld) d = ld;
            else if (v instanceof Double n) d = n.isNaN() ? null : EXCEL_ZERO.plusDays(n.longValue());
            else {
                String t = texto(v);
                if (t == null) return null;
                Matcher m;
                if (SERIE.matcher(t).matches()) d = EXCEL_ZERO.plusDays(Long.parseLong(t));
                else if ((m = DATA_BR.matcher(t)).matches())
                    d = LocalDate.of(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
                else if ((m = DATA_ISO.matcher(t)).matches())
                    d = LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            }
        } catch (DateTimeException | NumberFormatException e) {
            return null; // 31/02/2027 e afins
        }
        if (d == null || d.equals(DATA_MARCADOR) || d.getYear() < 1990 || d.getYear() > 2100) return null;
        return d;
    }

    static String tipoPadrao(Object v) {
        String t = texto(v);
        if (t == null) return "Outros";
        String conhecido = TIPOS.get(chave(t));
        return conhecido != null ? conhecido : t.substring(0, 1).toUpperCase(Locale.ROOT) + t.substring(1).toLowerCase(Locale.ROOT);
    }

    static Integer inteiro(Object v) {
        if (v == null) return null;
        try {
            double d = v instanceof Number n ? n.doubleValue() : Double.parseDouble(String.valueOf(v).trim().replace(",", "."));
            int i = (int) d;
            return i > 0 ? i : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
