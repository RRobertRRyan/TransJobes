package br.com.transjobes.epi.service;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reduz um cargo à sua função base, sem o nível de senioridade, para agrupar indicadores
 * ("Motorista SR", "Motorista PL" e "Motorista JR" viram "Motorista").
 *
 * <p>Regras:
 * <ul>
 *   <li>Marcadores de nível são removidos como palavras inteiras, em qualquer posição:
 *       SR, JR, PL, Pleno, Sênior, Júnior, Trainee, I a IV, 1 a 3 e "Nível".</li>
 *   <li>Maiúsculas, acentos, espaços repetidos (inclusive o espaço não separável) e conectores
 *       ("e", "/", "+", "&", "de", "da", "do"…) não diferenciam funções.</li>
 *   <li>Cargo vazio ou "Não informado" vira {@link #NAO_INFORMADO}.</li>
 *   <li>Se só sobrar nível (ex.: "Sênior"), o cargo é mantido como veio.</li>
 * </ul>
 */
public final class FuncaoBase {

    public static final String NAO_INFORMADO = "Não informado";

    /**
     * Funções combinadas e outros apelidos: chave da função (veja {@link #chave}) → nome exibido.
     * Para somar "Motorista e Operador" em "Motorista", troque o valor por "Motorista".
     * Para criar outro apelido, adicione uma linha com a chave em minúsculas e sem acentos.
     */
    static final Map<String, String> FUNCOES_COMBINADAS = Map.of(
            "motorista operador", "Motorista e Operador"
    );

    private static final Set<String> NIVEIS = Set.of(
            "sr", "jr", "pl", "pleno", "senior", "junior", "trainee",
            "i", "ii", "iii", "iv", "1", "2", "3", "nivel");

    private static final Set<String> CONECTORES = Set.of("e", "de", "da", "do", "das", "dos");

    private static final Pattern ESPACOS = Pattern.compile("[\\s\\u00A0\\u2007\\u202F]+");
    private static final Pattern NIVEL_NO_TEXTO = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])(sr|jr|pl|pleno|s[eê]nior|j[uú]nior|trainee|iv|i{1,3}|[123]|n[ií]vel)\\.?(?![\\p{L}\\p{N}])");
    private static final Pattern PARENTESES_VAZIOS = Pattern.compile("\\(\\s*\\)");
    private static final Pattern SEPARADOR_NAS_PONTAS = Pattern.compile("^[\\s\\-–—/+&,.]+|[\\s\\-–—/+&,.]+$");
    private static final Pattern NAO_ALFANUMERICO = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern NAO_ASCII = Pattern.compile("[^\\x00-\\x7F]");
    /** "Ã" ou "Â" seguidos de um caractere que o Windows-1252 usa para bytes de continuação do UTF-8. */
    private static final Pattern MOJIBAKE = Pattern.compile(
            "[ÃÂ][\\u0080-\\u00BF\\u0152\\u0153\\u0160\\u0161\\u0178\\u017D\\u017E\\u0192\\u02C6\\u02DC\\u2013-\\u2122]");
    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

    private FuncaoBase() {
    }

    /** Uma função base: a chave usada para agrupar e o nome exibido. */
    public record Funcao(String chave, String nome) {
    }

    /** Função base de um cargo. */
    public static Funcao de(String cargo) {
        String nome = semNivel(cargo);
        String chave = chave(nome);
        String apelido = FUNCOES_COMBINADAS.get(chave);
        if (apelido != null) {
            return new Funcao(chave(apelido), apelido);
        }
        return new Funcao(chave, nome);
    }

    /** O cargo sem marcadores de nível, com espaços limpos e a grafia original. */
    public static String semNivel(String cargo) {
        String limpo = limpar(cargo);
        if (limpo.isEmpty() || chaveDe(limpo).equals("nao informado")) {
            return NAO_INFORMADO;
        }
        String sem = NIVEL_NO_TEXTO.matcher(limpo).replaceAll(" ");
        sem = PARENTESES_VAZIOS.matcher(sem).replaceAll(" ");
        sem = limpar(SEPARADOR_NAS_PONTAS.matcher(limpar(sem)).replaceAll(""));
        return chaveDe(sem).isEmpty() ? limpo : sem;
    }

    /** Chave de agrupamento: palavras sem acento, em minúsculas, sem níveis nem conectores. */
    public static String chave(String cargo) {
        String nome = semNivel(cargo);
        String chave = chaveDe(nome);
        // Cargo só com nível ("Sênior"): agrupa pelo próprio texto para não juntar coisas diferentes.
        return chave.isEmpty() ? semAcento(nome).toLowerCase(Locale.ROOT) : chave;
    }

    /**
     * Agrupa itens pela função base. O nome de cada grupo é a grafia mais frequente; no empate,
     * a com mais acentos ("Máquinas" vence "Maquinas") e depois a ordem alfabética.
     */
    public static <T> Map<Funcao, List<T>> agrupar(Collection<T> itens, Function<T, String> cargo) {
        Map<String, List<T>> porChave = new LinkedHashMap<>();
        Map<String, Map<String, Integer>> grafias = new LinkedHashMap<>();
        for (T item : itens) {
            Funcao f = de(cargo.apply(item));
            porChave.computeIfAbsent(f.chave(), k -> new ArrayList<>()).add(item);
            grafias.computeIfAbsent(f.chave(), k -> new LinkedHashMap<>()).merge(f.nome(), 1, Integer::sum);
        }
        Map<Funcao, List<T>> resultado = new LinkedHashMap<>();
        porChave.forEach((chave, lista) -> resultado.put(new Funcao(chave, grafiaPreferida(grafias.get(chave))), lista));
        return resultado;
    }

    private static String grafiaPreferida(Map<String, Integer> contagem) {
        return contagem.entrySet().stream()
                .min(Comparator.<Map.Entry<String, Integer>>comparingInt(e -> -e.getValue())
                        .thenComparingInt(e -> -acentos(e.getKey()))
                        .thenComparing(Map.Entry::getKey))
                .map(Map.Entry::getKey)
                .orElse(NAO_INFORMADO);
    }

    private static int acentos(String s) {
        return (int) NAO_ASCII.matcher(s).results().count();
    }

    private static String chaveDe(String texto) {
        return Arrays.stream(NAO_ALFANUMERICO.split(semAcento(texto).toLowerCase(Locale.ROOT)))
                .filter(p -> !p.isEmpty() && !NIVEIS.contains(p) && !CONECTORES.contains(p))
                .collect(Collectors.joining(" "));
    }

    private static String semAcento(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    }

    private static String limpar(String s) {
        return s == null ? "" : ESPACOS.matcher(consertarAcentos(s)).replaceAll(" ").trim();
    }

    /**
     * Desfaz acentos corrompidos por dupla conversão de codificação ("NÃ£o" ou "NÃƒÂ£o" -> "Não"): o texto UTF-8
     * foi lido como Windows-1252 uma ou mais vezes. Só troca quando a reconversão é UTF-8 válido.
     */
    static String consertarAcentos(String s) {
        String atual = s;
        for (int i = 0; i < 3 && MOJIBAKE.matcher(atual).find(); i++) {
            try {
                ByteBuffer bytes = WINDOWS_1252.newEncoder()
                        .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(atual));
                atual = StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(bytes).toString();
            } catch (CharacterCodingException e) {
                break;
            }
        }
        return atual;
    }
}
