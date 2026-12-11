package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.DashboardDTO.Alerta;
import br.com.transjobes.epi.dto.DashboardDTO.ItemRanking;
import br.com.transjobes.epi.dto.DashboardDTO.SerieMensal;
import br.com.transjobes.epi.dto.DashboardDTO.VisaoGeral;
import br.com.transjobes.epi.service.DashboardService;
import br.com.transjobes.epi.service.planilha.EscritorPlanilha.Col;
import br.com.transjobes.epi.service.planilha.EscritorPlanilha.Tipo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Exportação da Visão Geral (.xlsx com uma aba por bloco, ou .csv em seções) com os mesmos filtros da tela.
 * Como as demais exportações, fica atrás de /api/planilhas (só almoxarifado) e neutraliza textos com cara de fórmula.
 */
@Service
@RequiredArgsConstructor
public class ExportacaoVisaoGeralService {

    private final DashboardService dashboard;

    private static final Map<String, String> SEVERIDADE = Map.of("CRITICA", "Crítico", "ALTA", "Alto", "MEDIA", "Médio");
    private static final DateTimeFormatter MES = DateTimeFormatter.ofPattern("MM/yyyy");

    /** Arquivo gerado: conteúdo, extensão e tipo. */
    public record Arquivo(byte[] bytes, String extensao) {}

    @Transactional(readOnly = true)
    public Arquivo exportar(LocalDate inicio, LocalDate fim, String categoria, String setor, String formato) {
        VisaoGeral d = dashboard.visaoGeral(inicio, fim, categoria, setor);
        String filtros = ExportacaoPlanilhaService.filtros(
                "Período", ExportacaoPlanilhaService.periodo(inicio, fim), "Categoria", categoria, "Equipe", setor);
        return "csv".equalsIgnoreCase(formato) ? new Arquivo(csv(d, filtros), "csv") : new Arquivo(xlsx(d, filtros), "xlsx");
    }

    // ================================================================== xlsx

    byte[] xlsx(VisaoGeral d, String filtros) {
        String titulo = ExportacaoPlanilhaService.titulo("Visão Geral", filtros);
        try (EscritorPlanilha xl = new EscritorPlanilha()) {
            var resumo = xl.aba("Resumo", List.of(new Col("Indicador", Tipo.TEXTO), new Col("Valor", Tipo.DECIMAL),
                    new Col("Observação", Tipo.TEXTO)));
            resumo.titulo(titulo).cabecalho();
            for (Object[] l : indicadores(d)) resumo.linha(l);
            resumo.finalizar();

            var tend = xl.aba("Tendência", List.of(new Col("Mês", Tipo.TEXTO), new Col("Saídas (R$)", Tipo.MOEDA),
                    new Col("Entradas (R$)", Tipo.MOEDA), new Col("Baixas (R$)", Tipo.MOEDA),
                    new Col("Itens entregues", Tipo.INTEIRO), new Col("Itens comprados", Tipo.INTEIRO),
                    new Col("Mês do período anterior", Tipo.TEXTO), new Col("Saídas no período anterior (R$)", Tipo.MOEDA)));
            tend.titulo(titulo).cabecalho();
            List<SerieMensal> ant = d.tendenciaAnterior() == null ? List.of() : d.tendenciaAnterior();
            for (int i = 0; i < d.tendencia().size(); i++) {
                SerieMensal s = d.tendencia().get(i);
                SerieMensal a = i < ant.size() ? ant.get(i) : null;
                tend.linha(mes(s.mes()), s.saidas(), s.entradas(), s.baixas(), s.qtdSaidas(), s.qtdEntradas(),
                        a != null ? mes(a.mes()) : null, a != null ? a.saidas() : null);
            }
            tend.total("Total", 1, 2, 3, 4, 5, 7);
            tend.finalizar();

            var cats = xl.aba("Categorias", List.of(new Col("Categoria", Tipo.TEXTO), new Col("Entregue (R$)", Tipo.MOEDA),
                    new Col("Itens", Tipo.INTEIRO), new Col("% do total", Tipo.DECIMAL),
                    new Col("Período anterior (R$)", Tipo.MOEDA), new Col("Variação %", Tipo.DECIMAL)));
            cats.titulo(ExportacaoPlanilhaService.titulo("Visão Geral · custo por categoria (todas as categorias)", filtros)).cabecalho();
            BigDecimal totalCat = soma(d.custoPorCategoria());
            for (ItemRanking c : d.custoPorCategoria()) {
                BigDecimal anterior = valorAnterior(d, c.nome());
                cats.linha(c.nome(), c.valor(), c.quantidade(), pct(c.valor(), totalCat), anterior, variacao(c.valor(), anterior));
            }
            cats.total("Total", 1, 2, 4);
            cats.finalizar();

            var top = xl.aba("Top EPIs", List.of(new Col("Posição", Tipo.INTEIRO), new Col("EPI", Tipo.TEXTO),
                    new Col("Itens entregues", Tipo.INTEIRO), new Col("Custo (R$)", Tipo.MOEDA)));
            top.titulo(titulo).cabecalho();
            int pos = 1;
            for (ItemRanking t : d.topEpis()) top.linha(pos++, t.nome(), t.quantidade(), t.valor());
            top.finalizar();

            var al = xl.aba("Alertas", List.of(new Col("Severidade", Tipo.TEXTO), new Col("Tipo", Tipo.TEXTO),
                    new Col("Código", Tipo.TEXTO), new Col("EPI", Tipo.TEXTO), new Col("Saldo", Tipo.INTEIRO),
                    new Col("Mínimo", Tipo.INTEIRO), new Col("CA", Tipo.TEXTO), new Col("Validade do CA", Tipo.DATA),
                    new Col("Descrição", Tipo.TEXTO)));
            al.titulo(titulo).cabecalho();
            for (Alerta a : d.alertas())
                al.linha(SEVERIDADE.getOrDefault(a.severidade(), a.severidade()), a.tipo().equals("CA") ? "CA" : "Estoque",
                        a.referencia(), a.descricao(), a.saldo(), a.minimo(), a.ca(), a.validadeCa(), a.mensagem());
            al.finalizar();
            return xl.bytes();
        }
    }

    private static List<Object[]> indicadores(VisaoGeral d) {
        List<Object[]> l = new ArrayList<>();
        l.add(new Object[]{"Valor em estoque (R$)", d.valorEmEstoque(), "saldo atual × valor unitário"});
        l.add(new Object[]{"Custo de EPIs entregues (R$)", d.custoSaidasPeriodo(), null});
        l.add(new Object[]{"Variação do custo vs. período anterior (%)", d.variacaoCustoPct(),
                d.variacaoCustoPct() == null ? "sem período anterior para comparar" : null});
        l.add(new Object[]{"Itens entregues", d.itensEntreguesPeriodo(), "unidades no período"});
        l.add(new Object[]{"Funcionários atendidos", d.funcionariosAtendidos(), "receberam ao menos 1 EPI"});
        l.add(new Object[]{"EPIs abaixo do mínimo", d.episAbaixoMinimo(), null});
        l.add(new Object[]{"CAs vencidos ou a vencer em 90 dias", d.casVencendo90Dias(), null});
        return l;
    }

    // ================================================================== csv

    /** CSV para Excel em pt-BR: BOM UTF-8, separador ";", vírgula decimal, seções separadas por linha em branco. */
    byte[] csv(VisaoGeral d, String filtros) {
        var out = new StringBuilder("﻿");
        linha(out, ExportacaoPlanilhaService.titulo("Visão Geral", filtros));
        out.append("\r\n");
        linha(out, "Indicador", "Valor", "Observação");
        for (Object[] l : indicadores(d)) linha(out, l);
        out.append("\r\n");

        linha(out, "Mês", "Saídas (R$)", "Entradas (R$)", "Baixas (R$)", "Itens entregues", "Itens comprados",
                "Mês do período anterior", "Saídas no período anterior (R$)");
        List<SerieMensal> ant = d.tendenciaAnterior() == null ? List.of() : d.tendenciaAnterior();
        for (int i = 0; i < d.tendencia().size(); i++) {
            SerieMensal s = d.tendencia().get(i);
            SerieMensal a = i < ant.size() ? ant.get(i) : null;
            linha(out, mes(s.mes()), s.saidas(), s.entradas(), s.baixas(), s.qtdSaidas(), s.qtdEntradas(),
                    a != null ? mes(a.mes()) : null, a != null ? a.saidas() : null);
        }
        out.append("\r\n");

        linha(out, "Categoria", "Entregue (R$)", "Itens", "% do total", "Período anterior (R$)", "Variação %");
        BigDecimal totalCat = soma(d.custoPorCategoria());
        for (ItemRanking c : d.custoPorCategoria()) {
            BigDecimal anterior = valorAnterior(d, c.nome());
            linha(out, c.nome(), c.valor(), c.quantidade(), pct(c.valor(), totalCat), anterior, variacao(c.valor(), anterior));
        }
        out.append("\r\n");

        linha(out, "Posição", "EPI", "Itens entregues", "Custo (R$)");
        int pos = 1;
        for (ItemRanking t : d.topEpis()) linha(out, pos++, t.nome(), t.quantidade(), t.valor());
        out.append("\r\n");

        linha(out, "Severidade", "Tipo", "Código", "EPI", "Saldo", "Mínimo", "CA", "Validade do CA", "Descrição");
        for (Alerta a : d.alertas())
            linha(out, SEVERIDADE.getOrDefault(a.severidade(), a.severidade()), a.tipo().equals("CA") ? "CA" : "Estoque",
                    a.referencia(), a.descricao(), a.saldo(), a.minimo(), a.ca(),
                    a.validadeCa() != null ? a.validadeCa().format(PlanilhaUtil.DATA_BR) : null, a.mensagem());
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void linha(StringBuilder out, Object... valores) {
        for (int i = 0; i < valores.length; i++) {
            if (i > 0) out.append(';');
            out.append(celula(valores[i]));
        }
        out.append("\r\n");
    }

    /** Número com vírgula decimal; texto neutralizado contra fórmula e entre aspas quando precisa. */
    static String celula(Object v) {
        if (v == null) return "";
        if (v instanceof BigDecimal b) return decimal(b);
        if (v instanceof Double n) return decimal(BigDecimal.valueOf(n));
        if (v instanceof Number n) return n.toString();
        String s = PlanilhaUtil.sanitizarExportacao(v.toString());
        return s.matches("(?s).*[;\"\\r\\n].*") ? '"' + s.replace("\"", "\"\"") + '"' : s;
    }

    private static String decimal(BigDecimal b) {
        var f = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.forLanguageTag("pt-BR")));
        f.setGroupingUsed(false);
        return f.format(b);
    }

    // ================================================================== auxiliares

    private static String mes(String ym) {
        return YearMonth.parse(ym).format(MES);
    }

    private static BigDecimal soma(List<ItemRanking> l) {
        return l.stream().map(ItemRanking::valor).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal valorAnterior(VisaoGeral d, String nome) {
        if (d.custoPorCategoriaAnterior() == null) return null;
        return d.custoPorCategoriaAnterior().stream().filter(a -> a.nome() != null && a.nome().equals(nome))
                .map(ItemRanking::valor).findFirst().orElse(BigDecimal.ZERO);
    }

    private static BigDecimal pct(BigDecimal v, BigDecimal total) {
        return total.signum() == 0 ? null : v.multiply(BigDecimal.valueOf(100)).divide(total, 1, RoundingMode.HALF_UP);
    }

    private static BigDecimal variacao(BigDecimal atual, BigDecimal anterior) {
        return anterior == null || anterior.signum() == 0 ? null
                : atual.subtract(anterior).multiply(BigDecimal.valueOf(100)).divide(anterior, 1, RoundingMode.HALF_UP);
    }
}
