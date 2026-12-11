package br.com.transjobes.epi.service;

import br.com.transjobes.epi.dto.MovimentacaoFiltro;
import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.Movimentacao;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.repository.EpiRepository;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Filtros globais da Visão Geral: categoria (tudo) e equipe (só entregas a funcionários). */
class DashboardVisaoGeralFiltrosTest {

    MovimentacaoService movService = mock(MovimentacaoService.class);
    EpiRepository epiRepo = mock(EpiRepository.class);
    DashboardService service = new DashboardService(movService, epiRepo, mock(FuncionarioRepository.class));

    static final LocalDate INI = LocalDate.of(2026, 1, 1), FIM = LocalDate.of(2026, 3, 31);

    static Funcionario func(long id, String setor) {
        Funcionario f = new Funcionario();
        f.setId(id);
        f.setSetor(setor);
        return f;
    }

    static Epi epi(long id, String categoria, int saldo, int minimo) {
        Epi e = new Epi();
        e.setId(id);
        e.setCodigo("E" + id);
        e.setDescricao("EPI " + id);
        e.setCategoria(categoria);
        e.setSaldoAtual(saldo);
        e.setEstoqueMinimo(minimo);
        e.setEstoqueMaximo(100);
        e.setValorUnitario(BigDecimal.TEN);
        return e;
    }

    static Movimentacao mov(TipoMovimentacao tipo, Epi e, Funcionario f, int qtd, String valor) {
        return mov(tipo, e, f, qtd, valor, LocalDate.of(2026, 2, 10));
    }

    static Movimentacao mov(TipoMovimentacao tipo, Epi e, Funcionario f, int qtd, String valor, LocalDate data) {
        Movimentacao m = new Movimentacao();
        m.setTipo(tipo);
        m.setData(data);
        m.setEpi(e);
        m.setFuncionario(f);
        m.setQuantidade(qtd);
        m.setValorTotal(new BigDecimal(valor));
        return m;
    }

    @Test
    void equipeFiltraSoEntregasDosFuncionariosDaEquipe() {
        Epi luva = epi(1, "Luvas", 0, 5);
        var inocencia = func(1, "Equipe Inocência - MS");
        var thiago = func(2, "Equipe Itiquira - MT (Thiago Castro)");
        when(movService.buscarEntidades(any())).thenReturn(List.of(
                mov(TipoMovimentacao.ENTREGA, luva, inocencia, 2, "20.00"),
                mov(TipoMovimentacao.ENTREGA, luva, thiago, 3, "30.00"),
                mov(TipoMovimentacao.ENTRADA, luva, null, 10, "100.00")));
        when(epiRepo.findByAtivoTrueOrderByDescricaoAsc()).thenReturn(List.of(luva));

        // grafia diferente da equipe (caixa/acentos) também bate
        var r = service.visaoGeral(INI, FIM, null, "equipe inocencia - ms");

        assertThat(r.custoSaidasPeriodo()).isEqualByComparingTo("20.00");
        assertThat(r.itensEntreguesPeriodo()).isEqualTo(2);
        assertThat(r.funcionariosAtendidos()).isEqualTo(1);
        // entrada não tem funcionário: sai da tendência quando há equipe
        assertThat(r.tendencia()).allSatisfy(s -> assertThat(s.entradas()).isEqualByComparingTo("0"));
        // estoque e CA não são de equipe: continuam completos
        assertThat(r.episAbaixoMinimo()).isEqualTo(1);
    }

    @Test
    void categoriaFiltraMovimentacoesEstoqueEAlertas() {
        Epi luva = epi(1, "Luvas", 0, 5);
        Epi bota = epi(2, "Calçado", 1, 5);
        var f1 = func(1, null);
        // o serviço de movimentações aplica a categoria do filtro; aqui o mock faz o mesmo
        when(movService.buscarEntidades(any())).thenAnswer(inv -> {
            MovimentacaoFiltro filtro = inv.getArgument(0);
            var todas = List.of(mov(TipoMovimentacao.ENTREGA, luva, f1, 1, "10.00"),
                    mov(TipoMovimentacao.ENTREGA, bota, f1, 1, "30.00"));
            return todas.stream().filter(m -> filtro.categoria() == null
                    || filtro.categoria().equals(m.getEpi().getCategoria())).toList();
        });
        when(epiRepo.findByAtivoTrueOrderByDescricaoAsc()).thenReturn(List.of(luva, bota));

        var r = service.visaoGeral(INI, FIM, "Calçado", null);

        var filtros = ArgumentCaptor.forClass(MovimentacaoFiltro.class);
        verify(movService, times(5)).buscarEntidades(filtros.capture());
        // KPIs e tendências filtrados; só as 2 consultas da rosca (atual e anterior) sem categoria
        assertThat(filtros.getAllValues()).filteredOn(f -> f.categoria() == null).hasSize(2);
        assertThat(r.custoSaidasPeriodo()).isEqualByComparingTo("30.00");
        assertThat(r.custoPorCategoria()).extracting("nome").containsExactlyInAnyOrder("Calçado", "Luvas");
        assertThat(r.episAbaixoMinimo()).isEqualTo(1);
        assertThat(r.valorEmEstoque()).isEqualByComparingTo("10");
        assertThat(r.alertas()).extracting("epiId").containsOnly(2L);
    }

    @Test
    void semFiltrosNadaMuda() {
        Epi luva = epi(1, "Luvas", 0, 5);
        when(movService.buscarEntidades(any())).thenReturn(List.of(
                mov(TipoMovimentacao.ENTREGA, luva, func(1, null), 1, "10.00"),
                mov(TipoMovimentacao.ENTRADA, luva, null, 10, "100.00")));
        when(epiRepo.findByAtivoTrueOrderByDescricaoAsc()).thenReturn(List.of(luva));

        var r = service.visaoGeral(INI, FIM, " ", "");

        assertThat(r.custoSaidasPeriodo()).isEqualByComparingTo("10.00");
        assertThat(r.tendencia()).anySatisfy(s -> assertThat(s.entradas()).isEqualByComparingTo("100.00"));
    }

    @Test
    void periodoAnteriorAlinhadoMesAMesECategoriasDoPeriodoAnterior() {
        Epi luva = epi(1, "Luvas", 10, 5);
        Epi bota = epi(2, "Calçado", 10, 5);
        var f = func(1, null);
        when(movService.buscarEntidades(any())).thenAnswer(inv -> {
            MovimentacaoFiltro filtro = inv.getArgument(0);
            if (!filtro.inicio().isBefore(INI)) return List.of(mov(TipoMovimentacao.ENTREGA, luva, f, 1, "10.00"));
            // período anterior: só entregas quando a consulta pede só saídas (custo); tudo na tendência
            var entrega = mov(TipoMovimentacao.ENTREGA, bota, f, 2, "50.00", LocalDate.of(2025, 11, 5));
            var entrada = mov(TipoMovimentacao.ENTRADA, bota, null, 5, "80.00", LocalDate.of(2025, 10, 3));
            return filtro.tipos() == null ? List.of(entrega, entrada) : List.of(entrega);
        });
        when(epiRepo.findByAtivoTrueOrderByDescricaoAsc()).thenReturn(List.of(luva, bota));

        var r = service.visaoGeral(INI, FIM, null, null);

        // jan–mar ↔ out–dez do ano anterior, mês a mês
        assertThat(r.tendenciaAnterior()).extracting("mes").containsExactly("2025-10", "2025-11", "2025-12");
        assertThat(r.tendenciaAnterior().get(0).entradas()).isEqualByComparingTo("80.00");
        assertThat(r.tendenciaAnterior().get(1).saidas()).isEqualByComparingTo("50.00");
        assertThat(r.custoPorCategoriaAnterior()).singleElement()
                .satisfies(c -> {
                    assertThat(c.nome()).isEqualTo("Calçado");
                    assertThat(c.valor()).isEqualByComparingTo("50.00");
                });
    }
}
