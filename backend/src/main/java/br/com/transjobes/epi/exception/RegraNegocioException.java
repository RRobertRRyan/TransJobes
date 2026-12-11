package br.com.transjobes.epi.exception;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Violação de regra de negócio (ex.: saldo insuficiente, duplicidade). Retorna HTTP 422.
 * {@code campos} detalha erros por campo/linha (ex.: "linha-3" -> "Dia 4: chegada menor que a saída").
 */
public class RegraNegocioException extends RuntimeException {

    private final transient Map<String, String> campos;

    public RegraNegocioException(String mensagem) { this(mensagem, null); }

    public RegraNegocioException(String mensagem, Map<String, String> campos) {
        super(mensagem);
        this.campos = campos == null || campos.isEmpty() ? null : Collections.unmodifiableMap(new LinkedHashMap<>(campos));
    }

    public Map<String, String> getCampos() { return campos; }
}
