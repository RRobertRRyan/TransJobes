package br.com.transjobes.epi.service.planilha;

import java.util.Arrays;
import java.util.List;

/**
 * Os pontos de importação e o layout de colunas de cada um. É a mesma definição que gera a planilha modelo,
 * valida os cabeçalhos do arquivo enviado e localiza cada coluna (a ordem das colunas no arquivo não importa).
 */
public enum ModeloPlanilha {

    ESTOQUE("estoque", "Estoque", "modelo-importacao-estoque", List.of(
            col("codigo", "Código", true, "texto (até 20)", "EPI-0101", "Chave do item: se o código já existir, o item é atualizado",
                    "Cód", "Cod", "Código do item"),
            col("descricao", "Descrição", true, "texto (até 120)", "Luva de vaqueta", "Não pode repetir a de outro item",
                    "Item", "Produto", "Item/Descrição", "Material", "Descrição do item", "Nome do item"),
            col("categoria", "Categoria", true, "texto (até 60)", "Proteção das Mãos", "Ex.: Calçado, Uniforme, Proteção das Mãos"),
            col("ca", "CA", false, "texto (até 20)", "12345", "Certificado de Aprovação"),
            col("validadeCa", "Validade do CA", false, "data dd/mm/aaaa", "31/12/2027", null, "Validade CA"),
            col("estoqueMinimo", "Estoque mínimo", true, "inteiro ≥ 0", "10", null, "Mínimo"),
            col("estoqueMaximo", "Estoque máximo", true, "inteiro ≥ mínimo", "50", null, "Máximo"),
            col("valorUnitario", "Valor unitário (R$)", true, "número ≥ 0", "12,90", null, "Valor unitário", "Preço",
                    "Preço unitário", "Valor_Unitario", "Vlr unitário", "Valor unit"),
            col("observacoes", "Observações", false, "texto (até 255)", "", null, "Obs"),
            // só em planilhas operacionais (fora do modelo): valor total da linha ÷ quantidade = valor unitário
            extra("quantidade", "Quantidade", "Qtd_Recebida", "Qtd Recebida", "QTD", "Qtde", "Qtd_Solicitada", "Qtd Solicitada"),
            extra("valorTotal", "Valor total (R$)", "Valor Total", "Valor_NF", "Valor NF", "Valor da NF", "Total"))),

    COLABORADORES("colaboradores", "Colaboradores", "modelo-importacao-colaboradores", List.of(
            col("matricula", "Matrícula", true, "texto (até 20)", "1001", "Chave do colaborador: se a matrícula já existir, o cadastro é atualizado",
                    "Matricula", "Mat", "Registro", "Chapa", "Nº matrícula"),
            col("nome", "Nome", true, "texto (até 120)", "Maria da Silva", null, "Nome completo",
                    "Colaborador", "Funcionário", "Nome do colaborador", "Nome do funcionário"),
            col("cpf", "CPF", false, "000.000.000-00", "529.982.247-25", "Dígitos verificadores conferidos; não pode repetir"),
            col("cargo", "Cargo", true, "texto (até 80)", "Operador de máquinas", null, "Função", "Cargo/Função"),
            col("setor", "Setor / equipe", false, "texto (até 80)", "Equipe Inocência - MS", "Use o nome exato da equipe para o encarregado enxergar o colaborador", "Setor", "Equipe",
                    "Departamento", "Lotação"),
            col("dataAdmissao", "Data de admissão", false, "data dd/mm/aaaa (não futura)", "15/03/2024", null, "Admissão", "Data admissão"),
            col("ativo", "Ativo", false, "Sim / Não (vazio = Sim)", "Sim", null, "Situação"),
            col("observacoes", "Observações", false, "texto (até 255)", "", null))),

    ENTRADAS("entradas", "Entradas", "modelo-importacao-entradas", List.of(
            col("data", "Data", true, "data dd/mm/aaaa (não futura)", "05/12/2026", null, "Data da entrada", "Data de recebimento",
                    "Data_Recebimento", "Data Recebimento", "Data Compra", "Data da compra", "Data_Compra"),
            col("codigo", "Código do item", true, "código cadastrado no estoque", "EPI-0101", "O item precisa existir no estoque", "Código", "Código do EPI"),
            col("quantidade", "Quantidade", true, "inteiro > 0", "20", null, "Qtd", "Qtde",
                    "Qtd_Recebida", "Qtd Recebida", "Quantidade recebida"),
            col("valorUnitario", "Valor unitário (R$)", false, "número ≥ 0 (vazio = preço do cadastro)", "12,90", "Atualiza o preço de referência do item", "Valor unitário", "Preço"),
            col("documento", "Nota fiscal / documento", true, "texto (até 40)", "NF 123456", "Mesmo documento + item não pode ser lançado duas vezes", "Nota fiscal", "NF", "Documento",
                    "Numero_NF", "Número NF", "Número da NF", "NF / Cupom", "Cupom", "Nº NF"),
            col("fornecedor", "Fornecedor", false, "texto (até 120)", "Distribuidora Exemplo Ltda", null),
            col("observacoes", "Observações", false, "texto (até 255)", "", null, "Obs"),
            // planilhas de recebimento/compras sem o código: o item é achado pela descrição
            extra("descricao", "Descrição", "Item", "Produto", "Item/Descrição", "Material", "Descrição do item"),
            extra("valorTotal", "Valor total (R$)", "Valor Total", "Valor_NF", "Valor NF", "Valor da NF", "Total"))),

    VEICULOS("veiculos", "Veículos", "modelo-importacao-veiculos", List.of(
            col("frotaNumero", "Frota nº", true, "texto (até 10)", "F-10", "Chave do veículo/máquina",
                    "Frota", "Nº frota", "N° frota", "Número da frota", "Nº da frota", "Frota_Numero", "Prefixo"),
            col("tipo", "Tipo", false, "Veículo ou Máquina (vazio: Veículo com placa, Máquina sem)", "Veículo", null, "Tipo de veículo"),
            col("equipamento", "Equipamento", true, "texto (até 120)", "Caminhão basculante", null,
                    "Descrição do equipamento", "Veículo", "Máquina"),
            col("marca", "Marca", false, "texto (até 60)", "Volvo", null, "Fabricante"),
            col("modelo", "Modelo", false, "texto (até 60)", "FMX 500", null),
            col("anoFabricacao", "Ano de fabricação", false, "ano (1950 a 2100)", "2020", null, "Ano", "Ano fab"),
            col("placa", "Placa", false, "AAA0A00", "ABC1D23", "Obrigatória para veículo"),
            col("observacoes", "Observações", false, "texto (até 255)", "", null, "Obs"),
            // controles de frota: Ativo/Inativo (só vale para veículo novo; o de quem já existe não muda)
            extra("situacao", "Situação", "Status", "Ativo", "Status da frota"))),

    // ---- destinos que só existem na importação com vários destinos (planilha de gestão de frotas)

    ORDENS_SERVICO("ordens-servico", "Ordens de serviço", null, List.of(
            extra("numero", "Nº da OS", "ID OS", "Nº OS", "N° OS", "No OS", "Número da OS", "Numero OS", "OS", "Nº"),
            extra("dataAbertura", "Data de abertura", "Data Abertura", "Abertura", "Data da abertura", "Data"),
            extra("solicitante", "Solicitante", "Solicitado por"),
            extra("descricao", "Descrição do serviço", "Descrição", "Serviço", "Problema", "Defeito"),
            extra("frota", "Frota", "Frota / Equipamento", "Frota/Equipamento", "Frota nº", "Nº frota", "Prefixo", "Veículo"),
            extra("status", "Status", "Situação"),
            extra("prioridade", "Prioridade", "Prioridade/Urgencia", "Prioridade / Urgência", "Urgência"),
            extra("dataConclusao", "Data de conclusão", "Data Conclusão", "Conclusão", "Data de fechamento", "Fechamento"),
            extra("tipo", "Tipo", "Tipo de manutenção", "Tipo da OS"),
            extra("observacoes", "Observações", "Obs"))),

    DIARIO_BORDO("diario-bordo", "Diário de bordo", null, List.of(
            extra("data", "Data", "Data do Movimento", "Data do movimento", "Dia", "Data do lançamento"),
            extra("frota", "Frota nº", "Frota", "Nº frota", "N° frota", "Frota N°", "Prefixo"),
            extra("motorista", "Motorista/Operador", "Motorista", "Operador", "Condutor", "Motorista / Operador"),
            extra("medidorSaida", "KM inicial", "Km saída", "Saída", "Hodômetro inicial", "Horímetro inicial", "KM/HR inicial",
                    "Medidor inicial", "Km/Horímetro inicial"),
            extra("medidorRetorno", "KM final", "Km chegada", "Chegada", "Retorno", "Hodômetro final", "Horímetro final",
                    "KM/HR final", "Medidor final", "Km/Horímetro final"),
            extra("litros", "Litros", "Lts", "Lts abastecidos", "Litros abastecidos", "Abastecimento (L)"),
            extra("valor", "Valor (R$)", "Valor R$", "Valor", "Valor combustível", "Valor do abastecimento"),
            extra("destino", "Destino", "Local", "Serviço realizado", "Local / serviço"),
            extra("observacoes", "Observações", "Obs"))),

    REVISOES("revisoes", "Revisões", null, List.of(
            extra("frota", "Frota nº", "Frota", "Nº frota", "N° frota", "Frota N°", "Prefixo"),
            extra("dataUltimaRevisao", "Data da última revisão", "Data ultima revisao", "Última revisão", "Data da revisão"),
            extra("medidorUltimaRevisao", "Km da última revisão", "KM ultima revisão", "HR ultima revisão",
                    "Horímetro da última revisão", "Medidor da última revisão"),
            extra("medidorAtual", "Km atual", "HR atual", "Horímetro atual", "Hodômetro atual", "Medidor atual"),
            extra("intervalo", "Intervalo de revisão", "Parametro (Km)", "Parametro (Horas)", "Parâmetro (Km)",
                    "Parâmetro (Horas)", "Intervalo"),
            extra("validadeDias", "Validade (dias)", "Parametro (Dias)", "Parâmetro (Dias)"))),

    /** Grade mensal "Entregue / Não entregue" do diário: a frota nº e uma coluna por mês (cabeçalho com a data). */
    ENTREGAS_DIARIO("entregas-diario", "Entregas do diário", null, List.of(
            extra("frota", "Frota nº", "Frota", "Nº frota", "N° frota", "Frota N°", "Prefixo")));

    /**
     * {@code noModelo}: a coluna aparece na planilha modelo. As que não aparecem só são reconhecidas em planilhas
     * operacionais (ex.: valor total e quantidade de um controle de recebimentos).
     */
    public record Coluna(String campo, String titulo, boolean obrigatoria, String formato, String exemplo,
                         String ajuda, List<String> apelidos, boolean noModelo) {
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
        return new Coluna(campo, titulo, obrig, formato, exemplo, ajuda, List.of(apelidos), true);
    }

    private static Coluna extra(String campo, String titulo, String... apelidos) {
        return new Coluna(campo, titulo, false, null, null, null, List.of(apelidos), false);
    }

    public String slug() { return slug; }
    public String aba() { return aba; }
    public String arquivoModelo() { return arquivoModelo; }
    public List<Coluna> colunas() { return colunas; }

    /** Colunas da planilha modelo (sem as reconhecidas só em planilhas operacionais). */
    public List<Coluna> colunasDoModelo() { return colunas.stream().filter(Coluna::noModelo).toList(); }

    /**
     * Importação flexível: aceita planilhas operacionais (cabeçalho fora da linha 1, outros nomes de coluna,
     * várias abas) e só exige as colunas essenciais. O estoque só precisa da descrição; com todas as colunas
     * obrigatórias do modelo presentes, vale a regra do modelo (o código atualiza o item inteiro).
     */
    public boolean flexivel() { return this == ESTOQUE || this == VEICULOS; }

    /** Colunas sem as quais o arquivo é recusado. */
    public List<Coluna> essenciais() {
        if (this == ESTOQUE) return List.of(coluna("descricao"));
        if (this == VEICULOS) return List.of(coluna("frotaNumero"));
        return colunas.stream().filter(Coluna::obrigatoria).toList();
    }

    /** O cabeçalho tem todas as colunas obrigatórias do modelo. */
    public boolean temTodasObrigatorias(java.util.Set<String> campos) {
        return colunas.stream().filter(Coluna::obrigatoria).allMatch(c -> campos.contains(c.campo()));
    }

    public Coluna coluna(String campo) {
        return colunas.stream().filter(c -> c.campo().equals(campo)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(campo));
    }

    /**
     * Destinos que só a importação com vários destinos conhece (sem planilha modelo nem importação avulsa):
     * OS, diário de bordo, revisões e entregas do diário.
     */
    public boolean soImportacaoGeral() { return arquivoModelo == null; }

    /** "estoque" | "colaboradores" | "entradas" | "veiculos" (o que vem na URL). */
    public static ModeloPlanilha doSlug(String slug) {
        return Arrays.stream(values()).filter(m -> m.slug.equalsIgnoreCase(slug)).findFirst().orElse(null);
    }
}
