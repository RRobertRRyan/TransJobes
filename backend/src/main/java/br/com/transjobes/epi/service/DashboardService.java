package br.com.transjobes.epi.service;

import br.com.transjobes.epi.dto.DashboardDTO.*;
import br.com.transjobes.epi.dto.MovimentacaoFiltro;
import br.com.transjobes.epi.model.*;
import br.com.transjobes.epi.repository.EpiRepository;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.service.planilha.PlanilhaUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Indicadores (BI) do módulo de EPIs. Agregações feitas em memória sobre o período filtrado. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DashboardService {

    private static final List<TipoMovimentacao> SAIDAS = List.of(TipoMovimentacao.ENTREGA);

    private final MovimentacaoService movService;
    private final EpiRepository epiRepo;
    private final FuncionarioRepository funcRepo;

    // ---------------------------------------------------------------- Visão Geral
    /**
     * Resumo executivo do período. {@code categoria} filtra tudo (movimentações, estoque e alertas);
     * {@code setor} (equipe) filtra só o que é entrega a funcionário: estoque e CA não pertencem a uma equipe,
     * e entradas/baixas não têm funcionário, por isso saem da tendência quando há equipe.
     */
    public VisaoGeral visaoGeral(LocalDate inicio, LocalDate fim, String categoria, String setor) {
        LocalDate[] p = periodoPadrao(inicio, fim);
        String cat = categoria == null || categoria.isBlank() ? null : categoria.trim();
        String equipe = setor == null || setor.isBlank() ? null : PlanilhaUtil.normalizar(setor);
        var movs = daEquipe(movService.buscarEntidades(new MovimentacaoFiltro(p[0], p[1], null, null, null, cat, null)), equipe);
        var entregas = movs.stream().filter(m -> m.getTipo() == TipoMovimentacao.ENTREGA).toList();

        // período anterior de mesmo tamanho, para a variação do custo
        long dias = ChronoUnit.DAYS.between(p[0], p[1]) + 1;
        var anteriores = daEquipe(movService.buscarEntidades(
                new MovimentacaoFiltro(p[0].minusDays(dias), p[0].minusDays(1), SAIDAS, null, null, cat, null)), equipe);
        BigDecimal custo = soma(entregas);
        BigDecimal custoAnterior = soma(anteriores);
        BigDecimal variacao = custoAnterior.signum() == 0 ? null
                : custo.subtract(custoAnterior).multiply(BigDecimal.valueOf(100))
                       .divide(custoAnterior, 1, RoundingMode.HALF_UP);

        var epis = epiRepo.findByAtivoTrueOrderByDescricaoAsc().stream()
                .filter(e -> cat == null || cat.equals(e.getCategoria())).toList();
        LocalDate limiteCa = LocalDate.now().plusDays(90);

        // todos os alertas (a tela mostra os primeiros e tem busca/abas; a exportação leva a lista inteira)
        List<Alerta> alertas = alertas(epis, LocalDate.now(), limiteCa, Integer.MAX_VALUE);

        // tendência do período anterior para comparação: os mesmos meses deslocados pelo nº de meses
        // do período (mês i do atual ↔ mês i do anterior), todos os tipos, mesmos filtros
        long meses = ChronoUnit.MONTHS.between(YearMonth.from(p[0]), YearMonth.from(p[1])) + 1;
        LocalDate a0 = p[0].minusMonths(meses), a1 = p[1].minusMonths(meses);
        var movsAnteriores = daEquipe(movService.buscarEntidades(
                new MovimentacaoFiltro(a0, a1, null, null, null, cat, null)), equipe);

        // a rosca de categorias é quem aplica o filtro de categoria: ela não se filtra (filtro cruzado),
        // para continuar mostrando todas as categorias com a escolhida em destaque
        var entregasRosca = cat == null ? entregas : daEquipe(movService.buscarEntidades(
                new MovimentacaoFiltro(p[0], p[1], SAIDAS, null, null, null, null)), equipe);
        var anterioresRosca = cat == null ? anteriores : daEquipe(movService.buscarEntidades(
                new MovimentacaoFiltro(p[0].minusDays(dias), p[0].minusDays(1), SAIDAS, null, null, null, null)), equipe);

        return new VisaoGeral(
                valorEmEstoque(epis),
                custo,
                variacao,
                entregas.stream().mapToLong(Movimentacao::getQuantidade).sum(),
                epis.stream().filter(e -> e.getStatus() == StatusEstoque.ABAIXO_MINIMO).count(),
                entregas.stream().map(m -> m.getFuncionario().getId()).distinct().count(),
                epis.stream().filter(e -> e.getValidadeCa() != null && e.getValidadeCa().isBefore(limiteCa)).count(),
                serieMensal(movs, p[0], p[1]),
                ranking(entregas, m -> m.getEpi().getId(), m -> m.getEpi().getDescricao(), 5),
                ranking(entregasRosca, m -> null, m -> m.getEpi().getCategoria(), 10),
                alertas,
                serieMensal(movsAnteriores, a0, a1),
                ranking(anterioresRosca, m -> null, m -> m.getEpi().getCategoria(), Integer.MAX_VALUE));
    }

    /** Só movimentações de funcionários da equipe (comparação sem caixa/acentos); sem equipe, todas. */
    static List<Movimentacao> daEquipe(List<Movimentacao> movs, String equipeNormalizada) {
        if (equipeNormalizada == null) return movs;
        return movs.stream()
                .filter(m -> m.getFuncionario() != null && m.getFuncionario().getSetor() != null
                        && PlanilhaUtil.normalizar(m.getFuncionario().getSetor()).equals(equipeNormalizada))
                .toList();
    }

    static final int MAX_ALERTAS = 10;
    private static final List<String> ORDEM_SEVERIDADE = List.of("CRITICA", "ALTA", "MEDIA");

    /**
     * Alertas ordenados por criticidade: severidade → estoque antes de CA → maior déficit relativo
     * (estoque) ou validade mais antiga (CA). Limitado a {@link #MAX_ALERTAS} (ou a {@code limite}).
     */
    static List<Alerta> alertas(List<Epi> epis, LocalDate hoje, LocalDate limiteCa) {
        return alertas(epis, hoje, limiteCa, MAX_ALERTAS);
    }

    static List<Alerta> alertas(List<Epi> epis, LocalDate hoje, LocalDate limiteCa, int limite) {
        record Item(Alerta a, int tipo, double chave) {}
        List<Item> itens = new ArrayList<>();
        for (Epi e : epis) {
            if (e.getStatus() == StatusEstoque.ABAIXO_MINIMO) {
                int saldo = e.getSaldoAtual(), min = e.getEstoqueMinimo();
                String sev = saldo <= 0 ? "CRITICA" : saldo * 2 < min ? "ALTA" : "MEDIA";
                double deficit = min == 0 ? 0 : (double) (min - saldo) / min;
                itens.add(new Item(new Alerta("ESTOQUE",
                        e.getDescricao() + ": saldo " + saldo + " (mínimo " + min + ")", e.getCodigo(),
                        e.getId(), e.getDescricao(), sev, saldo, min, e.getCa(), e.getValidadeCa()),
                        0, -deficit * 1_000_000 - (min - saldo)));
            }
            LocalDate v = e.getValidadeCa();
            if (v != null && v.isBefore(limiteCa)) {
                boolean vencido = v.isBefore(hoje);
                String sev = vencido ? "CRITICA" : !v.isAfter(hoje.plusDays(30)) ? "ALTA" : "MEDIA";
                itens.add(new Item(new Alerta("CA",
                        "CA " + e.getCa() + " de " + e.getDescricao() + (vencido ? " vencido em " : " vence em ") + v,
                        e.getCodigo(), e.getId(), e.getDescricao(), sev, e.getSaldoAtual(), e.getEstoqueMinimo(),
                        e.getCa(), v), 1, v.toEpochDay()));
            }
        }
        return itens.stream()
                .sorted(Comparator.<Item>comparingInt(i -> ORDEM_SEVERIDADE.indexOf(i.a().severidade()))
                        .thenComparingInt(Item::tipo).thenComparingDouble(Item::chave))
                .limit(limite).map(Item::a).toList();
    }

    // ---------------------------------------------------------------- Estoque
    public Estoque estoque(String categoria) {
        var epis = epiRepo.findByAtivoTrueOrderByDescricaoAsc().stream()
                .filter(e -> categoria == null || categoria.isBlank() || e.getCategoria().equals(categoria))
                .toList();
        Map<String, List<Epi>> porCat = epis.stream().collect(Collectors.groupingBy(Epi::getCategoria));
        var valorPorCategoria = porCat.entrySet().stream()
                .map(en -> new ItemRanking(null, en.getKey(),
                        en.getValue().stream().mapToLong(e -> Math.max(0, e.getSaldoAtual())).sum(),
                        valorEmEstoque(en.getValue())))
                .sorted(Comparator.comparing(ItemRanking::valor).reversed()).toList();
        var status = Arrays.stream(StatusEstoque.values())
                .map(s -> new ItemRanking(null, s.name(), epis.stream().filter(e -> e.getStatus() == s).count(), null))
                .toList();
        return new Estoque(
                epis.size(),
                epis.stream().mapToLong(e -> Math.max(0, e.getSaldoAtual())).sum(),
                valorEmEstoque(epis),
                epis.stream().filter(e -> e.getStatus() == StatusEstoque.ABAIXO_MINIMO).count(),
                epis.stream().filter(e -> e.getStatus() == StatusEstoque.ACIMA_MAXIMO).count(),
                epis.stream().filter(e -> e.getValidadeCa() != null && e.getValidadeCa().isBefore(LocalDate.now())).count(),
                valorPorCategoria, status);
    }

    // ---------------------------------------------------------------- Entradas / Saídas
    public Movimentos movimentos(MovimentacaoFiltro f) {
        LocalDate[] p = periodoPadrao(f.inicio(), f.fim());
        var movs = movService.buscarEntidades(new MovimentacaoFiltro(p[0], p[1], f.tipos(), f.epiId(),
                f.funcionarioId(), f.categoria(), f.busca()));
        long qtd = movs.stream().mapToLong(Movimentacao::getQuantidade).sum();
        BigDecimal total = soma(movs);
        return new Movimentos(
                movs.size(), qtd, total,
                movs.isEmpty() ? BigDecimal.ZERO : total.divide(BigDecimal.valueOf(movs.size()), 2, RoundingMode.HALF_UP),
                serieMensal(movs, p[0], p[1]),
                ranking(movs, m -> m.getEpi().getId(), m -> m.getEpi().getDescricao(), 10),
                ranking(movs.stream().filter(m -> m.getFuncionario() != null).toList(),
                        m -> m.getFuncionario().getId(), m -> m.getFuncionario().getNome(), 10),
                ranking(movs, m -> null, m -> m.getTipo().name(), 10),
                ranking(movs.stream().filter(m -> m.getFornecedor() != null).toList(),
                        m -> null, Movimentacao::getFornecedor, 10));
    }

    // ---------------------------------------------------------------- Funcionários
    public Funcionarios funcionarios(LocalDate inicio, LocalDate fim, String cargo) {
        LocalDate[] p = periodoPadrao(inicio, fim);
        var entregas = movService.buscarEntidades(filtro(p[0], p[1], SAIDAS)).stream()
                .filter(m -> cargo == null || cargo.isBlank() || cargo.equals(m.getFuncionario().getCargo()))
                .toList();
        var todos = funcRepo.findAll();
        long atendidos = entregas.stream().map(m -> m.getFuncionario().getId()).distinct().count();
        BigDecimal total = soma(entregas);
        return new Funcionarios(
                todos.stream().filter(Funcionario::getAtivo).count(),
                todos.stream().filter(fu -> !fu.getAtivo()).count(),
                atendidos,
                atendidos == 0 ? BigDecimal.ZERO : total.divide(BigDecimal.valueOf(atendidos), 2, RoundingMode.HALF_UP),
                ranking(entregas, m -> m.getFuncionario().getId(), m -> m.getFuncionario().getNome(), 10),
                custoPorFuncao(entregas));
    }

    /**
     * Custo das entregas por função base ({@link FuncaoBase}): soma os níveis de um mesmo cargo.
     * Sem limite de itens, para o total do gráfico bater com o total do período; o gráfico
     * mostra os maiores e junta o resto em "Demais".
     */
    static List<ItemRanking> custoPorFuncao(List<Movimentacao> entregas) {
        return FuncaoBase.agrupar(entregas, m -> m.getFuncionario().getCargo()).entrySet().stream()
                .map(en -> new ItemRanking(null, en.getKey().nome(),
                        en.getValue().stream().mapToLong(Movimentacao::getQuantidade).sum(),
                        soma(en.getValue())))
                .sorted(Comparator.comparing(ItemRanking::valor).reversed())
                .toList();
    }

    // ---------------------------------------------------------------- utilitários
    private static LocalDate[] periodoPadrao(LocalDate inicio, LocalDate fim) {
        LocalDate f = fim != null ? fim : LocalDate.now();
        LocalDate i = inicio != null ? inicio : f.minusMonths(11).withDayOfMonth(1);
        return new LocalDate[]{i, f};
    }

    private static MovimentacaoFiltro filtro(LocalDate i, LocalDate f, List<TipoMovimentacao> tipos) {
        return new MovimentacaoFiltro(i, f, tipos, null, null, null, null);
    }

    private static BigDecimal soma(Collection<Movimentacao> movs) {
        return movs.stream().map(Movimentacao::getValorTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal valorEmEstoque(Collection<Epi> epis) {
        return epis.stream()
                .map(e -> e.getValorUnitario().multiply(BigDecimal.valueOf(Math.max(0, e.getSaldoAtual()))))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static List<SerieMensal> serieMensal(List<Movimentacao> movs, LocalDate inicio, LocalDate fim) {
        Map<YearMonth, List<Movimentacao>> porMes = movs.stream()
                .collect(Collectors.groupingBy(m -> YearMonth.from(m.getData())));
        List<SerieMensal> serie = new ArrayList<>();
        for (YearMonth ym = YearMonth.from(inicio); !ym.isAfter(YearMonth.from(fim)); ym = ym.plusMonths(1)) {
            var lista = porMes.getOrDefault(ym, List.of());
            serie.add(new SerieMensal(ym.toString(),
                    somaTipo(lista, TipoMovimentacao.ENTRADA),
                    somaTipo(lista, TipoMovimentacao.ENTREGA),
                    somaTipo(lista, TipoMovimentacao.BAIXA),
                    qtdTipo(lista, TipoMovimentacao.ENTRADA),
                    qtdTipo(lista, TipoMovimentacao.ENTREGA)));
        }
        return serie;
    }

    private static BigDecimal somaTipo(List<Movimentacao> l, TipoMovimentacao t) {
        return soma(l.stream().filter(m -> m.getTipo() == t).toList());
    }

    private static long qtdTipo(List<Movimentacao> l, TipoMovimentacao t) {
        return l.stream().filter(m -> m.getTipo() == t).mapToLong(Movimentacao::getQuantidade).sum();
    }

    private static List<ItemRanking> ranking(List<Movimentacao> movs, Function<Movimentacao, Long> id,
                                             Function<Movimentacao, String> nome, int limite) {
        Map<String, List<Movimentacao>> grupos = movs.stream().collect(Collectors.groupingBy(nome));
        return grupos.entrySet().stream()
                .map(en -> new ItemRanking(id.apply(en.getValue().get(0)), en.getKey(),
                        en.getValue().stream().mapToLong(Movimentacao::getQuantidade).sum(),
                        soma(en.getValue())))
                .sorted(Comparator.comparing(ItemRanking::valor).reversed())
                .limit(limite)
                .toList();
    }
}
