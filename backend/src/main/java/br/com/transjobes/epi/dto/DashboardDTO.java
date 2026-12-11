package br.com.transjobes.epi.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Estruturas devolvidas pelos endpoints de dashboard. */
public final class DashboardDTO {

    private DashboardDTO() {}

    /** Ponto de série temporal mensal (ex.: "2026-03"). */
    public record SerieMensal(String mes, BigDecimal entradas, BigDecimal saidas, BigDecimal baixas,
                              long qtdEntradas, long qtdSaidas) {}

    /** Item de ranking genérico (EPI, funcionário, categoria, cargo...). */
    public record ItemRanking(Long id, String nome, long quantidade, BigDecimal valor) {}

    /**
     * Alerta acionável da Visão Geral. {@code severidade}: CRITICA (saldo zerado / CA vencido),
     * ALTA (saldo abaixo da metade do mínimo / CA vence em até 30 dias) ou MEDIA.
     * A lista já vem ordenada por criticidade; os totais ficam nos KPIs (episAbaixoMinimo, casVencendo90Dias).
     */
    public record Alerta(String tipo, String mensagem, String referencia, Long epiId, String descricao,
                         String severidade, Integer saldo, Integer minimo, String ca, LocalDate validadeCa) {}

    /**
     * Visão Geral – Resumo Executivo: 6 KPIs + tendência.
     * {@code tendenciaAnterior}: os mesmos meses do período anterior (mês i ↔ mês i da tendência);
     * {@code custoPorCategoriaAnterior}: entregas por categoria no período anterior de mesmo nº de dias
     * (a mesma base de {@code variacaoCustoPct}). As duas listas por categoria ignoram o filtro de categoria
     * (a rosca é quem o aplica) e respeitam o de equipe.
     */
    public record VisaoGeral(
            BigDecimal valorEmEstoque,
            BigDecimal custoSaidasPeriodo,
            BigDecimal variacaoCustoPct,
            long itensEntreguesPeriodo,
            long episAbaixoMinimo,
            long funcionariosAtendidos,
            long casVencendo90Dias,
            List<SerieMensal> tendencia,
            List<ItemRanking> topEpis,
            List<ItemRanking> custoPorCategoria,
            List<Alerta> alertas,
            List<SerieMensal> tendenciaAnterior,
            List<ItemRanking> custoPorCategoriaAnterior) {}

    public record Estoque(
            long totalItens,
            long unidadesEmEstoque,
            BigDecimal valorEmEstoque,
            long abaixoMinimo,
            long acimaMaximo,
            long caVencido,
            List<ItemRanking> valorPorCategoria,
            List<ItemRanking> statusDistribuicao) {}

    public record Movimentos(
            long registros,
            long quantidade,
            BigDecimal valorTotal,
            BigDecimal ticketMedio,
            List<SerieMensal> porMes,
            List<ItemRanking> porEpi,
            List<ItemRanking> porFuncionario,
            List<ItemRanking> porTipo,
            List<ItemRanking> porFornecedor) {}

    public record Funcionarios(
            long ativos,
            long inativos,
            long atendidosPeriodo,
            BigDecimal custoMedioPorFuncionario,
            List<ItemRanking> rankingCusto,
            List<ItemRanking> custoPorCargo) {}
}
