package br.com.transjobes.epi.model;

/**
 * Tipos de movimentação, conforme a planilha "Controle de EPI/Uniforme".
 * <ul>
 *   <li>ENTRADA   – recebimento de compra (NF/fornecedor): soma ao saldo.</li>
 *   <li>ENTREGA   – saída para um funcionário (requisitante): subtrai do saldo.</li>
 *   <li>DEVOLUCAO – item devolvido em condições de uso: volta ao saldo.</li>
 *   <li>BAIXA     – descarte do item usado recolhido do funcionário (dano, vencimento):
 *                   não altera o saldo, apenas registra a perda e o custo.</li>
 * </ul>
 */
public enum TipoMovimentacao {
    ENTRADA(1),
    ENTREGA(-1),
    DEVOLUCAO(1),
    BAIXA(0);

    private final int sinal;

    TipoMovimentacao(int sinal) { this.sinal = sinal; }

    /** +1 entra no estoque, -1 sai, 0 não altera. */
    public int getSinal() { return sinal; }

    public boolean exigeFuncionario() { return this != ENTRADA; }
}
