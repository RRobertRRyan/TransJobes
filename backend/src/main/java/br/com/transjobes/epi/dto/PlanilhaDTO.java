package br.com.transjobes.epi.dto;

import java.util.List;

/** Importação e exportação de planilhas (.xlsx/.csv). */
public final class PlanilhaDTO {

    private PlanilhaDTO() {}

    /** Erro de uma linha do arquivo: {@code linha} é o número da linha no Excel (o cabeçalho é a linha 1). */
    public record ErroLinha(int linha, String mensagem, String aba) {
        public ErroLinha(int linha, String mensagem) { this(linha, mensagem, null); }
        public String texto() { return (aba != null ? "Aba \"" + aba + "\", linha " : "Linha ") + linha + ": " + mensagem; }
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
            List<String> avisos,
            /** Itens que já existiam e só tiveram campos vazios preenchidos (importação flexível do estoque). */
            int complementadas,
            /** Linhas repetidas no arquivo, somadas a outra linha do mesmo item. */
            int consolidadas,
            /** Itens que já existiam e não tinham nada a completar. */
            int semAlteracao,
            /** Abas do arquivo (.xlsx) e a aba lida. */
            List<String> abas,
            String aba) {}

    /**
     * Conferência antes de importar (nada é gravado): quantas linhas serão criadas/atualizadas e quais têm erro.
     * Problemas no arquivo todo (coluna obrigatória faltando, vazio, acima do limite) voltam como 422.
     */
    public record ResultadoValidacao(
            String modulo,
            int totalLinhas,
            int validas,
            int novas,
            int atualizacoes,
            List<ErroLinha> erros,
            List<String> avisos,
            int complementacoes,
            int consolidadas,
            int semAlteracao,
            List<String> abas,
            String aba) {}

    // ------------------------------------------------------------------ importação com vários destinos

    /**
     * Uma aba do arquivo e para onde ela vai.
     *
     * @param detectados    destinos reconhecidos pelas colunas (estoque, colaboradores, entradas, veiculos)
     * @param destinos      destinos usados (os detectados ou a escolha do usuário); vazio = aba ignorada
     * @param colunas       colunas reconhecidas
     * @param motivo        por que a aba ficou de fora (painel, vazia, sem colunas conhecidas)
     */
    public record AbaRoteada(String nome, Integer linhaCabecalho, int linhas, List<String> detectados, List<String> destinos,
                             List<String> colunas, String motivo) {}

    /**
     * O que vai (prévia) ou foi (importação) para um destino. {@code selecionado}: o destino será gravado.
     * {@code ignoradas}: linhas válidas que não geram registro (entrada sem NF ou já lançada).
     */
    public record ResumoDestino(String destino, String titulo, boolean selecionado, List<String> abas, int linhas,
                                int novos, int atualizados, int complementados, int consolidados, int semAlteracao,
                                int ignoradas, List<ErroLinha> erros, List<String> avisos) {}

    /** Prévia ({@code gravado} = false) ou resultado da importação com vários destinos. */
    public record AnaliseMultipla(List<AbaRoteada> abas, List<ResumoDestino> destinos, boolean gravado) {}

    /** Encarregado (para o filtro do relatório de saídas). */
    public record EncarregadoResumo(Long id, String nome, String setor) {}
}
