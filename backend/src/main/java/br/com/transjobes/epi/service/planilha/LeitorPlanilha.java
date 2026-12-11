package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.exception.RegraNegocioException;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Lê o arquivo enviado (.xlsx ou .csv) e devolve as linhas já mapeadas pelos cabeçalhos do {@link ModeloPlanilha}.
 *
 * <p>Segurança do upload:
 * <ul>
 *   <li>tamanho máximo conferido aqui (além do limite multipart do servidor);</li>
 *   <li>tipo REAL pelo conteúdo (assinatura), não pela extensão nem pelo Content-Type enviado pelo navegador:
 *       .xlsx tem de ser um pacote ZIP (PK\3\4); .csv tem de ser texto (sem bytes nulos nem assinatura de binário);</li>
 *   <li>proteção contra "zip bomb" (razão de compressão e tamanho por entrada do pacote) e limite de linhas;</li>
 *   <li>fórmulas NÃO são calculadas: usa-se o último valor salvo pelo Excel na célula (nenhuma fórmula do
 *       arquivo é executada no servidor).</li>
 * </ul>
 */
public final class LeitorPlanilha {

    private LeitorPlanilha() {}

    public enum Formato { XLSX, CSV }

    /** Célula com erro de fórmula (#N/D, #VALOR!, #REF!...). */
    public enum ErroCelula { ERRO }

    /** Uma linha de dados. {@code numero} é o número da linha como o usuário vê no Excel (cabeçalho = 1). */
    public record Linha(int numero, Map<String, Object> valores) {
        public Object get(String campo) { return valores.get(campo); }
    }

    public record Conteudo(Formato formato, List<Linha> linhas, List<String> colunasIgnoradas) {}

    private static final int MAX_COLUNAS = 60;

    static {
        // limites do POI para pacotes OOXML: barra arquivos com compressão anormal ("zip bomb")
        ZipSecureFile.setMinInflateRatio(0.01);
        ZipSecureFile.setMaxEntrySize(100L * 1024 * 1024);
    }

    // ------------------------------------------------------------------ validação do arquivo

    public static Formato validarArquivo(String nomeOriginal, byte[] bytes, long maxBytes) {
        if (bytes == null || bytes.length == 0) throw new RegraNegocioException("O arquivo está vazio.");
        if (bytes.length > maxBytes)
            throw new RegraNegocioException("Arquivo maior que o limite de " + (maxBytes / (1024 * 1024)) + " MB.");
        String nome = nomeOriginal == null ? "" : nomeOriginal.toLowerCase(Locale.ROOT).trim();
        boolean zip = comeca(bytes, 0x50, 0x4B, 0x03, 0x04);
        boolean ole2 = comeca(bytes, 0xD0, 0xCF, 0x11, 0xE0); // .xls antigo ou .xlsx protegido por senha

        if (nome.endsWith(".xlsx")) {
            if (ole2) throw new RegraNegocioException(
                    "O arquivo está no formato antigo (.xls) ou protegido por senha. Abra no Excel e salve como .xlsx sem senha.");
            if (!zip) throw new RegraNegocioException("O conteúdo do arquivo não é uma planilha .xlsx válida.");
            return Formato.XLSX;
        }
        if (nome.endsWith(".csv")) {
            if (zip || ole2 || pareceBinario(bytes))
                throw new RegraNegocioException("O conteúdo do arquivo não é um CSV (texto). Salve a planilha como .csv ou envie o .xlsx.");
            return Formato.CSV;
        }
        if (nome.endsWith(".xls")) throw new RegraNegocioException("Formato .xls não é aceito. Salve a planilha como .xlsx.");
        throw new RegraNegocioException("Envie um arquivo .xlsx ou .csv.");
    }

    private static boolean comeca(byte[] b, int... assinatura) {
        if (b.length < assinatura.length) return false;
        for (int i = 0; i < assinatura.length; i++) if ((b[i] & 0xFF) != assinatura[i]) return false;
        return true;
    }

    /** Texto não tem byte nulo; PDF, executável e imagens têm assinaturas conhecidas. */
    private static boolean pareceBinario(byte[] b) {
        int n = Math.min(b.length, 8192);
        for (int i = 0; i < n; i++) if (b[i] == 0) return true;
        return comeca(b, 0x25, 0x50, 0x44, 0x46) || comeca(b, 0x4D, 0x5A) || comeca(b, 0x89, 0x50, 0x4E, 0x47)
                || comeca(b, 0xFF, 0xD8, 0xFF) || comeca(b, 0x7F, 0x45, 0x4C, 0x46);
    }

    // ------------------------------------------------------------------ leitura

    public static Conteudo ler(ModeloPlanilha modelo, String nomeOriginal, byte[] bytes, long maxBytes, int maxLinhas) {
        Formato formato = validarArquivo(nomeOriginal, bytes, maxBytes);
        List<List<Object>> linhas = formato == Formato.XLSX ? lerXlsx(modelo, bytes, maxLinhas) : lerCsv(bytes, maxLinhas);
        return mapear(modelo, formato, linhas, maxLinhas);
    }

    /** Linhas brutas; a posição 0 de cada lista guarda o número da linha (Integer). */
    private static List<List<Object>> lerXlsx(ModeloPlanilha modelo, byte[] bytes, int maxLinhas) {
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            if (wb.getNumberOfSheets() == 0) throw new RegraNegocioException("A planilha não tem abas.");
            // usa a primeira aba cujo cabeçalho tenha as colunas obrigatórias (o modelo traz também a aba "Instruções")
            Sheet escolhida = null;
            for (int i = 0; i < wb.getNumberOfSheets() && escolhida == null; i++) {
                Sheet s = wb.getSheetAt(i);
                List<List<Object>> topo = linhasDaAba(s, 6);
                for (List<Object> l : topo) {
                    if (faltando(modelo, mapaCabecalho(modelo, l)).isEmpty()) { escolhida = s; break; }
                }
            }
            if (escolhida == null) escolhida = wb.getSheetAt(0);
            return linhasDaAba(escolhida, maxLinhas + 50);
        } catch (RegraNegocioException e) {
            throw e;
        } catch (Exception | OutOfMemoryError e) {
            throw new RegraNegocioException("Não foi possível ler a planilha: arquivo .xlsx inválido, corrompido ou fora dos limites de segurança.");
        }
    }

    static List<List<Object>> linhasDaAba(Sheet s, int limite) {
        List<List<Object>> out = new ArrayList<>();
        for (Row r : s) {
            List<Object> l = new ArrayList<>();
            l.add(r.getRowNum() + 1);
            int ultima = Math.min(Math.max(r.getLastCellNum(), 0), MAX_COLUNAS);
            for (int c = 0; c < ultima; c++) l.add(valor(r.getCell(c)));
            if (vazia(l)) continue; // linhas só com formatação (comuns no fim da planilha) não contam
            if (out.size() >= limite) {
                out.add(null); // marcador de "excedeu o limite"
                break;
            }
            out.add(l);
        }
        return out;
    }

    /** Valor da célula sem executar fórmulas: texto, número (Double), data (LocalDateTime), booleano ou erro. */
    static Object valor(Cell c) {
        if (c == null) return null;
        CellType t = c.getCellType();
        if (t == CellType.FORMULA) {
            // fórmula sem valor salvo (arquivo gerado por outro programa sem recalcular): o POI devolveria 0
            // silenciosamente; tratamos como erro da célula em vez de importar um zero falso
            if (c instanceof org.apache.poi.xssf.usermodel.XSSFCell x && !x.getCTCell().isSetV()) return ErroCelula.ERRO;
            t = c.getCachedFormulaResultType();
        }
        return switch (t) {
            case STRING -> c.getStringCellValue();
            case NUMERIC -> DateUtil.isCellDateFormatted(c) ? c.getLocalDateTimeCellValue() : (Object) c.getNumericCellValue();
            case BOOLEAN -> c.getBooleanCellValue();
            case ERROR -> ErroCelula.ERRO;
            default -> null;
        };
    }

    private static List<List<Object>> lerCsv(byte[] bytes, int maxLinhas) {
        String txt = decodificar(bytes);
        if (!txt.isEmpty() && txt.charAt(0) == '﻿') txt = txt.substring(1);
        int fimPrimeira = txt.indexOf('\n');
        String primeira = fimPrimeira < 0 ? txt : txt.substring(0, fimPrimeira);
        // Excel em português salva CSV com ";" — escolhe o separador mais frequente no cabeçalho
        char sep = contar(primeira, ';') >= contar(primeira, ',') ? ';' : ',';
        if (contar(primeira, '\t') > Math.max(contar(primeira, ';'), contar(primeira, ','))) sep = '\t';

        List<List<Object>> out = new ArrayList<>();
        List<Object> atual = new ArrayList<>();
        StringBuilder campo = new StringBuilder();
        boolean aspas = false;
        int registro = 1;
        atual.add(registro);
        for (int i = 0; i < txt.length(); i++) {
            char ch = txt.charAt(i);
            if (aspas) {
                if (ch == '"') {
                    if (i + 1 < txt.length() && txt.charAt(i + 1) == '"') { campo.append('"'); i++; }
                    else aspas = false;
                } else campo.append(ch);
            } else if (ch == '"' && campo.isEmpty()) {
                aspas = true;
            } else if (ch == sep) {
                if (atual.size() <= MAX_COLUNAS) atual.add(campo.toString());
                campo.setLength(0);
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < txt.length() && txt.charAt(i + 1) == '\n') i++;
                if (atual.size() <= MAX_COLUNAS) atual.add(campo.toString());
                campo.setLength(0);
                if (!vazia(atual)) out.add(atual);
                if (out.size() > maxLinhas + 50) { out.add(null); return out; }
                atual = new ArrayList<>();
                atual.add(++registro);
            } else campo.append(ch);
        }
        if (!campo.isEmpty() || atual.size() > 1) {
            atual.add(campo.toString());
            out.add(atual);
        }
        return out;
    }

    private static int contar(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++;
        return n;
    }

    /** UTF-8 estrito; se não for UTF-8 válido, assume Windows-1252 (CSV salvo pelo Excel no Windows). */
    private static String decodificar(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("windows-1252"));
        }
    }

    // ------------------------------------------------------------------ cabeçalhos e mapeamento

    private static Map<String, Integer> mapaCabecalho(ModeloPlanilha modelo, List<Object> linha) {
        Map<String, Integer> mapa = new HashMap<>();
        if (linha == null) return mapa;
        for (int i = 1; i < linha.size(); i++) {
            String h = PlanilhaUtil.normalizar(PlanilhaUtil.texto(linha.get(i)));
            if (h.isEmpty()) continue;
            for (ModeloPlanilha.Coluna c : modelo.colunas()) {
                if (mapa.containsKey(c.campo())) continue;
                boolean bate = h.equals(PlanilhaUtil.normalizar(c.titulo()))
                        || c.apelidos().stream().anyMatch(a -> h.equals(PlanilhaUtil.normalizar(a)));
                if (bate) { mapa.put(c.campo(), i); break; }
            }
        }
        return mapa;
    }

    private static List<String> faltando(ModeloPlanilha modelo, Map<String, Integer> mapa) {
        return modelo.colunas().stream().filter(c -> c.obrigatoria() && !mapa.containsKey(c.campo()))
                .map(ModeloPlanilha.Coluna::titulo).toList();
    }

    private static boolean vazia(List<Object> l) {
        if (l == null) return true;
        for (int i = 1; i < l.size(); i++) if (PlanilhaUtil.texto(l.get(i)) != null || l.get(i) instanceof ErroCelula) return false;
        return true;
    }

    private static Conteudo mapear(ModeloPlanilha modelo, Formato formato, List<List<Object>> brutas, int maxLinhas) {
        // cabeçalho: primeira linha não vazia
        int iCab = 0;
        while (iCab < brutas.size() && brutas.get(iCab) != null && vazia(brutas.get(iCab))) iCab++;
        if (iCab >= brutas.size() || brutas.get(iCab) == null)
            throw new RegraNegocioException("A planilha está vazia. Baixe o modelo e preencha a partir da linha 2.");
        List<Object> cab = brutas.get(iCab);
        Map<String, Integer> mapa = mapaCabecalho(modelo, cab);
        List<String> falta = faltando(modelo, mapa);
        if (!falta.isEmpty())
            throw new RegraNegocioException("Colunas obrigatórias não encontradas no cabeçalho: " + String.join(", ", falta)
                    + ". Use a planilha modelo.", Map.of("colunasFaltando", String.join("|", falta)));
        Set<Integer> usadas = new HashSet<>(mapa.values());
        List<String> ignoradas = new ArrayList<>();
        for (int i = 1; i < cab.size(); i++) {
            String t = PlanilhaUtil.texto(cab.get(i));
            if (t != null && !usadas.contains(i)) ignoradas.add(t);
        }

        List<Linha> linhas = new ArrayList<>();
        for (int k = iCab + 1; k < brutas.size(); k++) {
            List<Object> l = brutas.get(k);
            if (l == null || linhas.size() >= maxLinhas) {
                if (l == null || !vazia(l))
                    throw new RegraNegocioException("A planilha passa do limite de " + maxLinhas + " linhas por importação. Divida o arquivo.");
                continue;
            }
            if (vazia(l)) continue;
            Map<String, Object> valores = new HashMap<>();
            mapa.forEach((campo, idx) -> valores.put(campo, idx < l.size() ? l.get(idx) : null));
            linhas.add(new Linha((Integer) l.get(0), valores));
        }
        if (linhas.isEmpty()) throw new RegraNegocioException("A planilha não tem linhas de dados abaixo do cabeçalho.");
        return new Conteudo(formato, linhas, ignoradas);
    }
}
