package br.com.transjobes.epi.service.planilha;

import java.util.Arrays;
import java.util.List;

/**
 * Os três pontos de importação e o layout de colunas de cada um. É a mesma definição que gera a planilha modelo,
 * valida os cabeçalhos do arquivo enviado e localiza cada coluna (a ordem das colunas no arquivo não importa).
 */
public enum ModeloPlanilha {

    ESTOQUE("estoque", "Estoque", "modelo-importacao-estoque", List.of(
            col("codigo", "Código", true, "texto (até 20)", "EPI-0101", "Chave do item: se o código já existir, o item é atualizado"),
            col("descricao", "Descrição", true, "texto (até 120)", "Luva de vaqueta", "Não pode repetir a de outro item"),
            col("categoria", "Categoria", true, "texto (até 60)", "Proteção das Mãos", "Ex.: Calçado, Uniforme, Proteção das Mãos"),
            col("ca", "CA", false, "texto (até 20)", "12345", "Certificado de Aprovação"),
            col("validadeCa", "Validade do CA", false, "data dd/mm/aaaa", "31/12/2027", null, "Validade CA"),
            col("estoqueMinimo", "Estoque mínimo", true, "inteiro ≥ 0", "10", null, "Mínimo"),
            col("estoqueMaximo", "Estoque máximo", true, "inteiro ≥ mínimo", "50", null, "Máximo"),
            col("valorUnitario", "Valor unitário (R$)", true, "número ≥ 0", "12,90", null, "Valor unitário", "Preço"),
            col("observacoes", "Observações", false, "texto (até 255)", "", null))),

    COLABORADORES("colaboradores", "Colaboradores", "modelo-importacao-colaboradores", List.of(
            col("matricula", "Matrícula", true, "texto (até 20)", "1001", "Chave do colaborador: se a matrícula já existir, o cadastro é atualizado"),
            col("nome", "Nome", true, "texto (até 120)", "Maria da Silva", null, "Nome completo"),
            col("cpf", "CPF", false, "000.000.000-00", "529.982.247-25", "Dígitos verificadores conferidos; não pode repetir"),
            col("cargo", "Cargo", true, "texto (até 80)", "Operador de máquinas", null, "Função"),
            col("setor", "Setor / equipe", false, "texto (até 80)", "Equipe Inocência - MS", "Use o nome exato da equipe para o encarregado enxergar o colaborador", "Setor", "Equipe"),
            col("dataAdmissao", "Data de admissão", false, "data dd/mm/aaaa (não futura)", "15/03/2024", null, "Admissão"),
            col("ativo", "Ativo", false, "Sim / Não (vazio = Sim)", "Sim", null, "Situação"),
            col("observacoes", "Observações", false, "texto (até 255)", "", null))),

    ENTRADAS("entradas", "Entradas", "modelo-importacao-entradas", List.of(
            col("data", "Data", true, "data dd/mm/aaaa (não futura)", "05/12/2026", null, "Data da entrada", "Data de recebimento"),
            col("codigo", "Código do item", true, "código cadastrado no estoque", "EPI-0101", "O item precisa existir no estoque", "Código", "Código do EPI"),
            col("quantidade", "Quantidade", true, "inteiro > 0", "20", null, "Qtd", "Qtde"),
            col("valorUnitario", "Valor unitário (R$)", false, "número ≥ 0 (vazio = preço do cadastro)", "12,90", "Atualiza o preço de referência do item", "Valor unitário", "Preço"),
            col("documento", "Nota fiscal / documento", true, "texto (até 40)", "NF 123456", "Mesmo documento + item não pode ser lançado duas vezes", "Nota fiscal", "NF", "Documento"),
            col("fornecedor", "Fornecedor", false, "texto (até 120)", "Distribuidora Exemplo Ltda", null),
            col("observacoes", "Observações", false, "texto (até 255)", "", null)));

    public record Coluna(String campo, String titulo, boolean obrigatoria, String formato, String exemplo,
                         String ajuda, List<String> apelidos) {
        /** Cabeçalho como aparece no modelo: obrigatórias com asterisco. */
        public String cabecalho() { return obrigatoria ? titulo + " *" : titulo; }
    }

    private final String slug;
    private final String aba;
    private final String arquivoModelo;
    private final List<Coluna> colunas;

    ModeloPlanilha(String slug, String aba, String arquivoModelo, List<Coluna> colunas) {
        this.slug = slug;
        this.aba = aba;
        this.arquivoModelo = arquivoModelo;
        this.colunas = colunas;
    }

    private static Coluna col(String campo, String titulo, boolean obrig, String formato, String exemplo, String ajuda,
                              String... apelidos) {
        return new Coluna(campo, titulo, obrig, formato, exemplo, ajuda, List.of(apelidos));
    }

    public String slug() { return slug; }
    public String aba() { return aba; }
    public String arquivoModelo() { return arquivoModelo; }
    public List<Coluna> colunas() { return colunas; }

    public Coluna coluna(String campo) {
        return colunas.stream().filter(c -> c.campo().equals(campo)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(campo));
    }

    /** "estoque" | "colaboradores" | "entradas" (o que vem na URL). */
    public static ModeloPlanilha doSlug(String slug) {
        return Arrays.stream(values()).filter(m -> m.slug.equalsIgnoreCase(slug)).findFirst().orElse(null);
    }
}
