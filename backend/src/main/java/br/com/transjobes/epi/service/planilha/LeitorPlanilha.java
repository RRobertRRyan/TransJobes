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

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(LeitorPlanilha.class);

    private LeitorPlanilha() {}

    public enum Formato { XLSX, CSV }

    /** Célula com erro de fórmula (#N/D, #VALOR!, #REF!...). */
    public enum ErroCelula { ERRO }

    /** Uma linha de dados. {@code numero} é o número da linha como o usuário vê no Excel (cabeçalho = 1). */
    public record Linha(int numero, Map<String, Object> valores, String aba) {
        public Linha(int numero, Map<String, Object> valores) { this(numero, valores, null); }
        public Object get(String campo) { return valores.get(campo); }
    }

    /** Linhas brutas de uma aba (a posição 0 de cada lista é o número da linha); null no fim = passou do limite. */
    public record AbaBruta(String nome, List<List<Object>> linhas) {}

    /**
     * @param campos      campos do modelo encontrados no cabeçalho
     * @param abas        abas do arquivo (.xlsx; vazio no CSV)
     * @param aba         aba lida (null no CSV)
     * @param linhaCabecalho número da linha do cabeçalho, como o usuário vê no Excel
     */
    public record Conteudo(Formato formato, List<Linha> linhas, List<String> colunasIgnoradas, Set<String> campos,
                           List<String> abas, String aba, int linhaCabecalho) {
        public Conteudo(Formato formato, List<Linha> linhas, List<String> colunasIgnoradas) {
            this(formato, linhas, colunasIgnoradas, Set.of(), List.of(), null, 1);
        }
    }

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
        return ler(modelo, nomeOriginal, bytes, maxBytes, maxLinhas, null);
    }

    /**
     * @param aba aba escolhida pelo usuário (.xlsx); null = detecta a aba de dados: a que tem cabeçalho reconhecido
     *            e mais linhas (planilhas operacionais trazem também abas de painel, gráficos e instruções).
     */
    public static Conteudo ler(ModeloPlanilha modelo, String nomeOriginal, byte[] bytes, long maxBytes, int maxLinhas, String aba) {
        Formato formato = validarArquivo(nomeOriginal, bytes, maxBytes);
        if (formato == Formato.CSV) return mapear(modelo, formato, lerCsv(bytes, maxLinhas), maxLinhas, List.of(), null);
        return lerXlsx(modelo, bytes, maxLinhas, aba);
    }

    /** O cabeçalho é procurado nas primeiras linhas não vazias (planilhas operacionais têm título acima dele). */
    static final int LINHAS_BUSCA_CABECALHO = 10;
    /** Desempate entre abas com o mesmo volume de dados. */
    private static final List<String> ABAS_PREFERIDAS = List.of("estoque", "itens", "recebimentos", "comprasdiretas", "pedidos");

    private record AbaLida(String nome, List<List<Object>> linhas, int iCab, int colunas, int dados, boolean temValor) {}

    private static Conteudo lerXlsx(ModeloPlanilha modelo, byte[] bytes, int maxLinhas, String abaPedida) {
        List<AbaBruta> abas = abasDoXlsx(bytes, maxLinhas + 50);
        List<String> nomes = abas.stream().map(AbaBruta::nome).toList();
        AbaLida escolhida;
        if (abaPedida != null && !abaPedida.isBlank()) {
            int i = nomes.indexOf(abaPedida.trim());
            if (i < 0) {
                String alvo = PlanilhaUtil.normalizar(abaPedida);
                for (int k = 0; k < nomes.size() && i < 0; k++) if (PlanilhaUtil.normalizar(nomes.get(k)).equals(alvo)) i = k;
            }
            if (i < 0) throw new RegraNegocioException("A aba \"" + abaPedida.trim() + "\" não existe no arquivo. Abas: "
                    + String.join(", ", nomes) + ".");
            escolhida = lerAba(modelo, abas.get(i));
        } else {
            List<AbaLida> candidatas = new ArrayList<>();
            for (AbaBruta aba : abas) {
                AbaLida a = lerAba(modelo, aba);
                if (a.iCab() >= 0) candidatas.add(a);
            }
            // 1º cabeçalho com mais de uma coluna conhecida (descarta a aba "Instruções" e tabelas soltas),
            // 2º com coluna de valor (recebimentos/compras trazem o preço; pedidos, não), 3º mais linhas de dados,
            // 4º mais colunas reconhecidas, 5º nome conhecido
            escolhida = candidatas.stream().min(Comparator
                            .comparing((AbaLida a) -> a.colunas() < 2)
                            .thenComparing(a -> !a.temValor())
                            .thenComparing(AbaLida::dados, Comparator.reverseOrder())
                            .thenComparing(AbaLida::colunas, Comparator.reverseOrder())
                            .thenComparing(a -> {
                                int p = ABAS_PREFERIDAS.indexOf(PlanilhaUtil.normalizar(a.nome()));
                                return p < 0 ? Integer.MAX_VALUE : p;
                            }))
                    .orElseGet(() -> lerAba(modelo, abas.get(0)));
        }
        return mapear(modelo, Formato.XLSX, escolhida.linhas(), maxLinhas, nomes, escolhida.nome());
    }

    /** Abas do .xlsx lidas em fluxo ({@link LeitorXlsxFluxo}), com até {@code limite} linhas não vazias cada. */
    private static List<AbaBruta> abasDoXlsx(byte[] bytes, int limite) {
        List<AbaBruta> abas;
        try {
            abas = LeitorXlsxFluxo.ler(bytes, limite, MAX_COLUNAS);
        } catch (RegraNegocioException e) {
            throw e;
        } catch (Exception | OutOfMemoryError e) {
            log.warn("Planilha .xlsx recusada na leitura: {}", e.toString());
            throw new RegraNegocioException("Não foi possível ler a planilha: arquivo .xlsx inválido, corrompido ou fora dos limites de segurança.");
        }
        if (abas.isEmpty()) throw new RegraNegocioException("A planilha não tem abas.");
        return abas;
    }

    /**
     * Todas as abas do arquivo, sem mapear colunas (importação com vários destinos). O CSV vira uma aba só.
     */
    public static List<AbaBruta> lerAbas(String nomeOriginal, byte[] bytes, long maxBytes, int maxLinhas) {
        Formato formato = validarArquivo(nomeOriginal, bytes, maxBytes);
        if (formato == Formato.CSV) return List.of(new AbaBruta("CSV", lerCsv(bytes, maxLinhas)));
        return abasDoXlsx(bytes, maxLinhas + 50);
    }

    /**
     * Linhas de dados de uma aba mapeadas pelo cabeçalho da linha {@code iCab} (índice em {@code brutas}), com o nome
     * da aba em cada linha. Sem linhas de dados devolve a lista vazia (a aba só não contribui).
     */
    public static Conteudo mapearAba(ModeloPlanilha modelo, AbaBruta aba, int iCab, int maxLinhas) {
        List<List<Object>> brutas = aba.linhas();
        List<Object> cab = brutas.get(iCab);
        Map<String, Integer> mapa = mapaCabecalho(modelo, cab);
        List<Linha> linhas = new ArrayList<>();
        for (int k = iCab + 1; k < brutas.size(); k++) {
            List<Object> l = brutas.get(k);
            if (l == null || linhas.size() >= maxLinhas) {
                if (l == null || !vazia(l))
                    throw new RegraNegocioException("A aba \"" + aba.nome() + "\" passa do limite de " + maxLinhas
                            + " linhas por importação. Divida o arquivo.");
                continue;
            }
            if (vazia(l)) continue;
            Map<String, Object> valores = new HashMap<>();
            mapa.forEach((campo, idx) -> valores.put(campo, idx < l.size() ? l.get(idx) : null));
            linhas.add(new Linha((Integer) l.get(0), valores, aba.nome()));
        }
        return new Conteudo(null, linhas, List.of(), Set.copyOf(mapa.keySet()), List.of(), aba.nome(), (Integer) cab.get(0));
    }

    /**
     * O cabeçalho é o da planilha modelo do sistema: todas as colunas obrigatórias presentes e marcadas com "*"
     * (como o modelo baixado traz). Só aí a importação com vários destinos usa a regra do modelo (a chave atualiza o
     * registro inteiro); em qualquer outra planilha só completa campos vazios.
     */
    public static boolean ehModeloOficial(ModeloPlanilha modelo, List<Object> cabecalho) {
        Map<String, Integer> mapa = mapaCabecalho(modelo, cabecalho);
        for (ModeloPlanilha.Coluna c : modelo.colunas()) {
            if (!c.obrigatoria()) continue;
            Integer i = mapa.get(c.campo());
            String t = i == null ? null : PlanilhaUtil.texto(cabecalho.get(i));
            if (t == null || !t.endsWith("*")) return false;
        }
        return true;
    }

    private static AbaLida lerAba(ModeloPlanilha modelo, AbaBruta aba) {
        List<List<Object>> linhas = aba.linhas();
        int iCab = indiceCabecalho(modelo, linhas);
        if (iCab < 0) return new AbaLida(aba.nome(), linhas, -1, 0, 0, false);
        Map<String, Integer> mapa = mapaCabecalho(modelo, linhas.get(iCab));
        int colunas = mapa.size();
        boolean temValor = mapa.containsKey("valorUnitario") || mapa.containsKey("valorTotal");
        int dados = linhas.size() - iCab - 1; // linhasDaAba já descarta as vazias (o marcador de limite conta como excesso)
        return new AbaLida(aba.nome(), linhas, iCab, colunas, dados, temValor);
    }

    /**
     * Linha do cabeçalho entre as primeiras {@link #LINHAS_BUSCA_CABECALHO}: a que tem as colunas essenciais e
     * reconhece mais colunas; -1 se nenhuma tiver.
     */
    static int indiceCabecalho(ModeloPlanilha modelo, List<List<Object>> brutas) {
        int melhor = -1, melhorQtd = 0;
        for (int k = 0; k < brutas.size() && k < LINHAS_BUSCA_CABECALHO; k++) {
            List<Object> l = brutas.get(k);
            if (l == null) break;
            Map<String, Integer> mapa = mapaCabecalho(modelo, l);
            if (faltando(modelo, mapa).isEmpty() && mapa.size() > melhorQtd) { melhor = k; melhorQtd = mapa.size(); }
        }
        return melhor;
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

    /**
     * Campo → índice da coluna. Para cada campo vale o título do modelo e depois os apelidos, nessa ordem
     * (ex.: com "Qtd_Solicitada" e "Qtd_Recebida" no mesmo arquivo, a quantidade é a recebida). Uma coluna do
     * arquivo serve a um campo só.
     */
    static Map<String, Integer> mapaCabecalho(ModeloPlanilha modelo, List<Object> linha) {
        Map<String, Integer> mapa = new HashMap<>();
        if (linha == null) return mapa;
        Map<String, Integer> indices = new HashMap<>();
        for (int i = 1; i < linha.size(); i++) {
            String h = PlanilhaUtil.normalizar(PlanilhaUtil.texto(linha.get(i)));
            if (!h.isEmpty()) indices.putIfAbsent(h, i);
        }
        Set<Integer> usadas = new HashSet<>();
        for (ModeloPlanilha.Coluna c : modelo.colunas()) {
            List<String> nomes = new ArrayList<>();
            nomes.add(c.titulo());
            nomes.addAll(c.apelidos());
            for (String n : nomes) {
                Integer i = indices.get(PlanilhaUtil.normalizar(n));
                if (i != null && usadas.add(i)) { mapa.put(c.campo(), i); break; }
            }
        }
        return mapa;
    }

    private static List<String> faltando(ModeloPlanilha modelo, Map<String, Integer> mapa) {
        return modelo.essenciais().stream().filter(c -> !mapa.containsKey(c.campo()))
                .map(ModeloPlanilha.Coluna::titulo).toList();
    }

    private static boolean vazia(List<Object> l) {
        if (l == null) return true;
        for (int i = 1; i < l.size(); i++) if (PlanilhaUtil.texto(l.get(i)) != null || l.get(i) instanceof ErroCelula) return false;
        return true;
    }

    private static Conteudo mapear(ModeloPlanilha modelo, Formato formato, List<List<Object>> brutas, int maxLinhas,
                                   List<String> abas, String aba) {
        int iCab = indiceCabecalho(modelo, brutas);
        if (iCab < 0) {
            // nenhuma linha serve de cabeçalho: o erro lista o que falta na primeira linha preenchida
            int primeira = 0;
            while (primeira < brutas.size() && brutas.get(primeira) != null && vazia(brutas.get(primeira))) primeira++;
            if (primeira >= brutas.size() || brutas.get(primeira) == null)
                throw new RegraNegocioException("A planilha está vazia. Baixe o modelo e preencha a partir da linha 2.");
            List<String> falta = faltando(modelo, mapaCabecalho(modelo, brutas.get(primeira)));
            String msg = modelo.flexivel()
                    ? "Coluna obrigatória não encontrada no cabeçalho: " + modelo.essenciais().stream()
                        .filter(c -> falta.contains(c.titulo()))
                        .map(c -> c.titulo() + " (aceita também " + String.join(", ", c.apelidos().subList(0, Math.min(3, c.apelidos().size()))) + ")")
                        .collect(java.util.stream.Collectors.joining(", "))
                        + (aba != null ? ". O cabeçalho é procurado nas " + LINHAS_BUSCA_CABECALHO + " primeiras linhas da aba \"" + aba + "\"" : "")
                        + ". Use a planilha modelo ou uma planilha com essa coluna."
                    : "Colunas obrigatórias não encontradas no cabeçalho: " + String.join(", ", falta) + ". Use a planilha modelo.";
            throw new RegraNegocioException(msg, Map.of("colunasFaltando", String.join("|", falta)));
        }
        List<Object> cab = brutas.get(iCab);
        Map<String, Integer> mapa = mapaCabecalho(modelo, cab);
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
        return new Conteudo(formato, linhas, ignoradas, Set.copyOf(mapa.keySet()), abas, aba, (Integer) cab.get(0));
    }
}
