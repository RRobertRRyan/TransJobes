package br.com.transjobes.epi.dto;

import java.util.List;

/** Importação e exportação de planilhas (.xlsx/.csv). */
public final class PlanilhaDTO {

    private PlanilhaDTO() {}

    /** Erro de uma linha do arquivo: {@code linha} é o número da linha no Excel (o cabeçalho é a linha 1). */
    public record ErroLinha(int linha, String mensagem) {
        public String texto() { return "Linha " + linha + ": " + mensagem; }
    }

    /**
     * Resumo devolvido ao modal. As linhas válidas são gravadas numa única transação; as inválidas voltam em
     * {@code erros} (nada delas é gravado) para o usuário corrigir e reenviar só essas.
     */
    public record ResultadoImportacao(
            String modulo,
            int totalLinhas,
            int importadas,
            int criadas,
            int atualizadas,
            List<ErroLinha> erros,
            List<String> avisos) {}

    /** Encarregado (para o filtro do relatório de saídas). */
    public record EncarregadoResumo(Long id, String nome, String setor) {}
}
