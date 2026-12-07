package br.com.transjobes.epi.service;

import br.com.transjobes.epi.dto.DashboardDTO.Alerta;
import br.com.transjobes.epi.model.Epi;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Ordenação e severidade dos alertas da Visão Geral. */
class DashboardAlertasTest {

    private static final LocalDate HOJE = LocalDate.of(2026, 12, 7);
    private static long ids = 1;

    private static Epi epi(String nome, int saldo, int minimo, LocalDate validadeCa) {
        Epi e = new Epi();
        e.setId(ids++);
        e.setCodigo("C" + e.getId());
        e.setDescricao(nome);
        e.setSaldoAtual(saldo);
        e.setEstoqueMinimo(minimo);
        e.setEstoqueMaximo(Math.max(minimo * 2, 1));
        e.setCa(validadeCa == null ? null : "123");
        e.setValidadeCa(validadeCa);
        return e;
    }

    private static List<Alerta> alertas(Epi... epis) {
        return DashboardService.alertas(List.of(epis), HOJE, HOJE.plusDays(90));
    }

    @Test
    void ordenaPorCriticidade_saldoZeradoECaVencidoPrimeiro() {
        var r = alertas(
                epi("Leve", 9, 10, null),                       // MEDIA estoque
                epi("CA 60 dias", 50, 1, HOJE.plusDays(60)),     // MEDIA CA
                epi("Metade", 2, 10, null),                      // ALTA estoque (80% de déficit)
                epi("CA 10 dias", 50, 1, HOJE.plusDays(10)),     // ALTA CA
                epi("CA vencido", 50, 1, HOJE.minusDays(3)),     // CRITICA CA
                epi("Zerado", 0, 5, null));                      // CRITICA estoque

        assertThat(r).extracting(Alerta::descricao).containsExactly(
                "Zerado", "CA vencido", "Metade", "CA 10 dias", "Leve", "CA 60 dias");
        assertThat(r).extracting(Alerta::severidade).containsExactly(
                "CRITICA", "CRITICA", "ALTA", "ALTA", "MEDIA", "MEDIA");
    }

    @Test
    void dentroDaMesmaSeveridade_maiorDeficitRelativoECaMaisAntigoPrimeiro() {
        var r = alertas(
                epi("Déficit 60%", 4, 10, null),
                epi("Déficit 90%", 1, 10, null),
                epi("Vence dia 20", 50, 1, HOJE.plusDays(20)),
                epi("Vence dia 5", 50, 1, HOJE.plusDays(5)));
        assertThat(r).extracting(Alerta::descricao).containsExactly("Déficit 90%", "Déficit 60%", "Vence dia 5", "Vence dia 20");
    }

    @Test
    void trazDadosParaAcaoRapidaELimitaQuantidade() {
        List<Epi> muitos = new ArrayList<>();
        for (int i = 0; i < 15; i++) muitos.add(epi("Item " + i, 0, 3, null));
        var r = DashboardService.alertas(muitos, HOJE, HOJE.plusDays(90));
        assertThat(r).hasSize(DashboardService.MAX_ALERTAS);
        Alerta a = r.get(0);
        assertThat(a.tipo()).isEqualTo("ESTOQUE");
        assertThat(a.epiId()).isNotNull();
        assertThat(a.saldo()).isZero();
        assertThat(a.minimo()).isEqualTo(3);
        assertThat(a.mensagem()).contains("saldo 0").contains("mínimo 3");
    }

    @Test
    void itemSemProblemaNaoGeraAlerta() {
        assertThat(alertas(epi("Ok", 10, 5, HOJE.plusDays(200)), epi("Sem CA", 10, 5, null))).isEmpty();
    }
}
