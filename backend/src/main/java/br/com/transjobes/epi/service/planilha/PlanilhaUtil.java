package br.com.transjobes.epi.service.planilha;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Regras de conversão e de segurança compartilhadas pela importação e pela exportação de planilhas.
 *
 * <p><b>Formula injection (CSV/Excel injection):</b> um texto que começa com {@code = + - @} (ou TAB/CR) pode ser
 * interpretado como fórmula pelo Excel/LibreOffice/Google Sheets ao abrir ou reimportar o arquivo
 * (ex.: {@code =HYPERLINK("http://site-malicioso", "clique")} ou {@code =cmd|' /C calc'!A0}).
 * <ul>
 *   <li>na <b>exportação</b> esses textos recebem um apóstrofo na frente (recomendação OWASP): o valor aparece
 *       como texto e nunca é executado;</li>
 *   <li>na <b>importação</b> os caracteres de gatilho do início são removidos antes de gravar no banco, para que
 *       o dado não volte "armado" numa exportação futura feita por outra ferramenta.</li>
 * </ul>
 */
public final class PlanilhaUtil {

    private PlanilhaUtil() {}

    private static final Pattern GATILHO_FORMULA = Pattern.compile("^[=+\\-@\\t\\r\\n]");
    private static final Pattern GATILHOS_INICIAIS = Pattern.compile("^(?:'(?=[=+\\-@]))?[=+\\-@\\t\\r\\n\\s]+");
    private static final Pattern MILHAR_PONTO = Pattern.compile("^\\d{1,3}(\\.\\d{3})+$");
    private static final List<DateTimeFormatter> FORMATOS_DATA = List.of(
            DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("dd-MM-uuuu").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(ResolverStyle.STRICT));
    public static final DateTimeFormatter DATA_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    // ------------------------------------------------------------------ formula injection

    /** Exportação: neutraliza textos que o Excel interpretaria como fórmula. */
    public static String sanitizarExportacao(String v) {
        if (v == null || v.isEmpty()) return v;
        return GATILHO_FORMULA.matcher(v).find() ? "'" + v : v;
    }

    /** Importação: remove os caracteres de gatilho de fórmula do início do texto (e espaços). */
    public static String neutralizarImportacao(String v) {
        if (v == null) return null;
        String limpo = GATILHOS_INICIAIS.matcher(v).replaceFirst("").trim();
        return limpo.isEmpty() ? null : limpo;
    }

    public static boolean pareceFormula(String v) {
        return v != null && GATILHO_FORMULA.matcher(v).find();
    }

    // ------------------------------------------------------------------ cabeçalhos

    /** "Valor unitário (R$) *" → "valorunitariors": compara cabeçalhos sem acento, caixa, espaços ou símbolos. */
    public static String normalizar(String s) {
        if (s == null) return "";
        String semAcento = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return semAcento.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    // ------------------------------------------------------------------ conversões de valores de célula

    /**
     * Valor bruto de célula → texto. Números inteiros saem sem ",0" (matrícula 1234 digitada como número),
     * datas em dd/mm/aaaa e booleanos como Sim/Não. Espaços, inclusive o não separável, são aparados.
     */
    public static String texto(Object v) {
        if (v == null) return null;
        String s;
        if (v instanceof Double d) {
            s = (d == Math.rint(d) && !Double.isInfinite(d) && Math.abs(d) < 1e15)
                    ? String.valueOf(d.longValue()) : BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
        } else if (v instanceof LocalDate d) {
            s = d.format(DATA_BR);
        } else if (v instanceof LocalDateTime d) {
            s = d.toLocalDate().format(DATA_BR);
        } else if (v instanceof Boolean b) {
            s = b ? "Sim" : "Não";
        } else {
            s = v.toString();
        }
        s = s.replace(' ', ' ').trim();
        return s.isEmpty() ? null : s;
    }

    /** Número em formato brasileiro ou internacional: "R$ 1.234,56", "1234.56", "1.500" (milhar), 12,5. */
    public static BigDecimal numero(Object v) {
        if (v == null) return null;
        if (v instanceof Double d) {
            if (d.isNaN() || d.isInfinite()) throw new IllegalArgumentException("número inválido");
            return BigDecimal.valueOf(d);
        }
        if (v instanceof Boolean || v instanceof LocalDate || v instanceof LocalDateTime)
            throw new IllegalArgumentException("número inválido");
        String s = texto(v);
        if (s == null) return null;
        s = s.replaceAll("(?i)r\\$", "").replace(" ", "").replace(" ", "");
        boolean ponto = s.contains("."), virgula = s.contains(",");
        if (ponto && virgula) {
            // o último separador é o decimal: 1.234,56 (BR) ou 1,234.56 (EN)
            s = s.lastIndexOf(',') > s.lastIndexOf('.') ? s.replace(".", "").replace(',', '.') : s.replace(",", "");
        } else if (virgula) {
            s = s.replace(',', '.');
        } else if (ponto && MILHAR_PONTO.matcher(s).matches()) {
            s = s.replace(".", ""); // "1.500" = mil e quinhentos
        }
        if (!s.matches("^-?\\d+(\\.\\d+)?$")) throw new IllegalArgumentException("número inválido");
        return new BigDecimal(s);
    }

    /** Inteiro (quantidade, estoque mínimo...). 10,0 é aceito; 10,5 não. */
    public static Integer inteiro(Object v) {
        BigDecimal n = numero(v);
        if (n == null) return null;
        try {
            return n.stripTrailingZeros().intValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("deve ser um número inteiro");
        }
    }

    /** Data de célula de data, número de série do Excel ou texto dd/mm/aaaa · aaaa-mm-dd · dd-mm-aaaa. */
    public static LocalDate data(Object v) {
        if (v == null) return null;
        if (v instanceof LocalDate d) return d;
        if (v instanceof LocalDateTime d) return d.toLocalDate();
        if (v instanceof Double d) {
            // célula numérica sem formato de data: número de série do Excel (1 = 01/01/1900)
            if (d >= 1 && d < 2958466 && d == Math.rint(d))
                return org.apache.poi.ss.usermodel.DateUtil.getLocalDateTime(d).toLocalDate();
            throw new IllegalArgumentException("data inválida (use dd/mm/aaaa)");
        }
        String s = texto(v);
        if (s == null) return null;
        if (s.length() > 10 && s.matches("^\\d{4}-\\d{2}-\\d{2}[T ].*")) s = s.substring(0, 10);
        for (DateTimeFormatter f : FORMATOS_DATA) {
            try {
                return LocalDate.parse(s, f);
            } catch (DateTimeParseException ignored) {
                // tenta o próximo formato
            }
        }
        throw new IllegalArgumentException("data inválida (use dd/mm/aaaa)");
    }

    /** Sim/Não, S/N, true/false, 1/0, ativo/inativo, X. */
    public static Boolean booleano(Object v) {
        if (v == null) return null;
        if (v instanceof Boolean b) return b;
        if (v instanceof Double d) {
            if (d == 1) return true;
            if (d == 0) return false;
        }
        String s = normalizar(texto(v));
        if (s.isEmpty()) return null;
        return switch (s) {
            case "sim", "s", "true", "verdadeiro", "1", "ativo", "x", "yes", "y" -> true;
            case "nao", "n", "false", "falso", "0", "inativo", "no" -> false;
            default -> throw new IllegalArgumentException("use Sim ou Não");
        };
    }

    // ------------------------------------------------------------------ CPF

    /** Só os 11 dígitos; CPF digitado como número no Excel perde o zero da esquerda e é completado. */
    public static String digitosCpf(Object v) {
        String s = texto(v);
        if (s == null) return null;
        String d = s.replaceAll("\\D", "");
        if (v instanceof Double && d.length() < 11 && d.length() >= 9) d = "0".repeat(11 - d.length()) + d;
        return d;
    }

    /** Dígitos verificadores do CPF (rejeita também sequências repetidas como 111.111.111-11). */
    public static boolean cpfValido(String digitos) {
        if (digitos == null || !digitos.matches("\\d{11}") || digitos.chars().distinct().count() == 1) return false;
        for (int t = 9; t < 11; t++) {
            int soma = 0;
            for (int i = 0; i < t; i++) soma += (digitos.charAt(i) - '0') * (t + 1 - i);
            int dv = (soma * 10) % 11 % 10;
            if (dv != digitos.charAt(t) - '0') return false;
        }
        return true;
    }

    public static String formatarCpf(String d) {
        return d.substring(0, 3) + "." + d.substring(3, 6) + "." + d.substring(6, 9) + "-" + d.substring(9);
    }
}
