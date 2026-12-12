package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.service.planilha.LeitorPlanilha.AbaBruta;
import br.com.transjobes.epi.service.planilha.LeitorPlanilha.ErroCelula;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.ss.usermodel.BuiltinFormats;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.SAXParserFactory;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Leitura do .xlsx em fluxo (SAX): percorre o XML de cada aba sem montar a planilha na memória. Uma planilha de
 * gestão de frotas com 13 mil linhas de diário e muitas fórmulas (30 MB de XML) precisaria de ~1 GB no modelo de
 * objetos do POI; aqui, só as linhas lidas ficam na memória.
 *
 * <p>Devolve o mesmo que a leitura antiga célula a célula: texto, número (Double), data (LocalDateTime, pelo formato da
 * célula), booleano ou {@link ErroCelula} (erro de fórmula, ou fórmula sem valor salvo). Fórmulas não são calculadas.
 * O XML não pode ter DOCTYPE (sem entidades externas nem "billion laughs"); o pacote passa pelos limites de
 * {@code ZipSecureFile} (zip bomb) configurados em {@link LeitorPlanilha}.
 */
final class LeitorXlsxFluxo {

    private LeitorXlsxFluxo() {}

    /** Interrompe a leitura de uma aba que passou do limite de linhas. */
    private static final class Parar extends SAXException {
        Parar() { super("limite de linhas"); }
    }

    /**
     * Todas as abas, com até {@code limite} linhas não vazias cada (passando disso, a lista termina com null, como em
     * {@link LeitorPlanilha#linhasDaAba}).
     */
    static List<AbaBruta> ler(byte[] bytes, int limite, int maxColunas) throws Exception {
        try (OPCPackage pkg = OPCPackage.open(new ByteArrayInputStream(bytes))) {
            XSSFReader r = new XSSFReader(pkg);
            List<String> textos = textosCompartilhados(r);
            boolean[] estiloData = estilosDeData(r);
            List<AbaBruta> abas = new ArrayList<>();
            XSSFReader.SheetIterator it = (XSSFReader.SheetIterator) r.getSheetsData();
            while (it.hasNext()) {
                try (InputStream in = it.next()) {
                    LeitorAba h = new LeitorAba(textos, estiloData, limite, maxColunas);
                    try {
                        XMLReader x = leitorXml();
                        x.setContentHandler(h);
                        x.parse(new InputSource(in));
                    } catch (Parar fim) {
                        // passou do limite: a lista já termina com o marcador null
                    }
                    abas.add(new AbaBruta(it.getSheetName(), h.linhas));
                }
            }
            return abas;
        }
    }

    /**
     * Parser SAX seguro: DOCTYPE proibido (logo, nenhuma entidade além das cinco do XML). Sem DOCTYPE, os limites de
     * tamanho de entidade do JDK só contariam os &amp;quot; das fórmulas — o JDK 24+ recusaria planilhas grandes por isso.
     */
    static XMLReader leitorXml() throws Exception {
        SAXParserFactory f = SAXParserFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setFeature("http://xml.org/sax/features/external-general-entities", false);
        f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        XMLReader x = f.newSAXParser().getXMLReader();
        for (String p : List.of("jdk.xml.totalEntitySizeLimit", "jdk.xml.maxGeneralEntitySizeLimit",
                "http://www.oracle.com/xml/jaxp/properties/totalEntitySizeLimit",
                "http://www.oracle.com/xml/jaxp/properties/maxGeneralEntitySizeLimit")) {
            try {
                x.setProperty(p, "0");
            } catch (SAXException naoSuportada) {
                // JDK sem essa propriedade: o limite dele não se aplica
            }
        }
        return x;
    }

    // ------------------------------------------------------------------ textos e estilos

    private static List<String> textosCompartilhados(XSSFReader r) throws Exception {
        List<String> textos = new ArrayList<>();
        InputStream in;
        try {
            in = r.getSharedStringsData();
        } catch (Exception semTabela) {
            return textos;
        }
        if (in == null) return textos;
        try (in) {
            XMLReader x = leitorXml();
            x.setContentHandler(new DefaultHandler() {
                final StringBuilder atual = new StringBuilder();
                boolean emT, emFonetica;

                @Override public void startElement(String uri, String local, String q, Attributes a) {
                    switch (local) {
                        case "si" -> atual.setLength(0);
                        case "rPh" -> emFonetica = true;
                        case "t" -> emT = !emFonetica;
                        default -> { }
                    }
                }

                @Override public void endElement(String uri, String local, String q) {
                    switch (local) {
                        case "si" -> textos.add(atual.toString());
                        case "rPh" -> emFonetica = false;
                        case "t" -> emT = false;
                        default -> { }
                    }
                }

                @Override public void characters(char[] ch, int ini, int n) {
                    if (emT) atual.append(ch, ini, n);
                }
            });
            x.parse(new InputSource(in));
        }
        return textos;
    }

    /** Para cada estilo de célula (cellXfs), se o formato de número é de data. */
    private static boolean[] estilosDeData(XSSFReader r) throws Exception {
        InputStream in;
        try {
            in = r.getStylesData();
        } catch (Exception semEstilos) {
            return new boolean[0];
        }
        if (in == null) return new boolean[0];
        Map<Integer, String> formatos = new HashMap<>();
        List<Integer> xfs = new ArrayList<>();
        try (in) {
            XMLReader x = leitorXml();
            x.setContentHandler(new DefaultHandler() {
                boolean emCellXfs;

                @Override public void startElement(String uri, String local, String q, Attributes a) {
                    switch (local) {
                        case "numFmt" -> {
                            Integer id = inteiro(a.getValue("numFmtId"));
                            if (id != null) formatos.put(id, a.getValue("formatCode"));
                        }
                        case "cellXfs" -> emCellXfs = true;
                        case "xf" -> {
                            if (emCellXfs) {
                                Integer id = inteiro(a.getValue("numFmtId"));
                                xfs.add(id == null ? 0 : id);
                            }
                        }
                        default -> { }
                    }
                }

                @Override public void endElement(String uri, String local, String q) {
                    if (local.equals("cellXfs")) emCellXfs = false;
                }
            });
            x.parse(new InputSource(in));
        }
        boolean[] data = new boolean[xfs.size()];
        for (int i = 0; i < xfs.size(); i++) {
            int id = xfs.get(i);
            String formato = formatos.containsKey(id) ? formatos.get(id) : BuiltinFormats.getBuiltinFormat(id);
            data[i] = formato != null && DateUtil.isADateFormat(id, formato);
        }
        return data;
    }

    private static Integer inteiro(String s) {
        if (s == null) return null;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ aba

    private static final class LeitorAba extends DefaultHandler {
        final List<List<Object>> linhas = new ArrayList<>();
        private final List<String> textos;
        private final boolean[] estiloData;
        private final int limite, maxColunas;

        private List<Object> linha;
        private int numeroLinha, proximaColuna;
        // célula atual
        private int coluna;
        private String tipo;
        private int estilo;
        private boolean temFormula, temValor, emValor, emTextoInline, emInline;
        private final StringBuilder valor = new StringBuilder();

        LeitorAba(List<String> textos, boolean[] estiloData, int limite, int maxColunas) {
            this.textos = textos;
            this.estiloData = estiloData;
            this.limite = limite;
            this.maxColunas = maxColunas;
        }

        @Override public void startElement(String uri, String local, String q, Attributes a) {
            switch (local) {
                case "row" -> {
                    Integer r = inteiro(a.getValue("r"));
                    numeroLinha = r != null ? r : numeroLinha + 1;
                    linha = new ArrayList<>();
                    linha.add(numeroLinha);
                    proximaColuna = 0;
                }
                case "c" -> {
                    String ref = a.getValue("r");
                    coluna = ref != null ? indiceColuna(ref) : proximaColuna;
                    proximaColuna = coluna + 1;
                    tipo = a.getValue("t");
                    Integer s = inteiro(a.getValue("s"));
                    estilo = s == null ? 0 : s;
                    temFormula = temValor = false;
                    valor.setLength(0);
                }
                case "f" -> temFormula = true;
                case "v" -> { emValor = true; temValor = true; }
                case "is" -> emInline = true;
                case "t" -> { if (emInline) { emTextoInline = true; temValor = true; } }
                default -> { }
            }
        }

        @Override public void characters(char[] ch, int ini, int n) {
            if (emValor || emTextoInline) valor.append(ch, ini, n);
        }

        @Override public void endElement(String uri, String local, String q) throws SAXException {
            switch (local) {
                case "v" -> emValor = false;
                case "t" -> emTextoInline = false;
                case "is" -> emInline = false;
                case "c" -> {
                    if (linha == null || coluna >= maxColunas) return;
                    Object v = valorDaCelula();
                    if (v == null) return;
                    while (linha.size() <= coluna + 1) linha.add(null);
                    linha.set(coluna + 1, v);
                }
                case "row" -> {
                    List<Object> l = linha;
                    linha = null;
                    if (l == null || vazia(l)) return; // linhas só com formatação não contam
                    if (linhas.size() >= limite) {
                        linhas.add(null); // marcador de "excedeu o limite"
                        throw new Parar();
                    }
                    linhas.add(l);
                }
                default -> { }
            }
        }

        private Object valorDaCelula() {
            String s = valor.toString();
            if (!temValor) return temFormula ? ErroCelula.ERRO : null; // fórmula sem valor salvo: não vira zero falso
            if (tipo == null || tipo.equals("n")) {
                if (s.isBlank()) return null;
                double d;
                try {
                    d = Double.parseDouble(s.trim());
                } catch (NumberFormatException e) {
                    return s;
                }
                if (estilo < estiloData.length && estiloData[estilo] && DateUtil.isValidExcelDate(d))
                    return DateUtil.getLocalDateTime(d);
                return d;
            }
            return switch (tipo) {
                case "s" -> {
                    Integer i = inteiro(s);
                    yield i != null && i >= 0 && i < textos.size() ? textos.get(i) : null;
                }
                case "inlineStr", "str" -> s;
                case "b" -> "1".equals(s.trim()) || "true".equalsIgnoreCase(s.trim());
                case "e" -> ErroCelula.ERRO;
                case "d" -> dataIso(s);
                default -> s;
            };
        }

        private static Object dataIso(String s) {
            try {
                return s.length() <= 10 ? LocalDate.parse(s.trim()).atStartOfDay() : LocalDateTime.parse(s.trim());
            } catch (Exception e) {
                return s;
            }
        }

        private static boolean vazia(List<Object> l) {
            for (int i = 1; i < l.size(); i++) {
                Object v = l.get(i);
                if (v instanceof ErroCelula || PlanilhaUtil.texto(v) != null) return false;
            }
            return true;
        }
    }

    /** "AB12" → 27 (A = 0). */
    static int indiceColuna(String ref) {
        int c = 0, i = 0;
        while (i < ref.length() && Character.isLetter(ref.charAt(i))) {
            c = c * 26 + (Character.toUpperCase(ref.charAt(i)) - 'A' + 1);
            i++;
        }
        return Math.max(c - 1, 0);
    }
}
