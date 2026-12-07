package br.com.transjobes.epi.exception;

/** Violação de regra de negócio (ex.: saldo insuficiente, duplicidade). Retorna HTTP 422. */
public class RegraNegocioException extends RuntimeException {
    public RegraNegocioException(String mensagem) { super(mensagem); }
}
