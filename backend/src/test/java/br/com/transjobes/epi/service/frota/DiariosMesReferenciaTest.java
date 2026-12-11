package br.com.transjobes.epi.service.frota;

import br.com.transjobes.epi.model.frota.DiarioEntrega;
import br.com.transjobes.epi.model.frota.Veiculo;
import br.com.transjobes.epi.service.frota.FrotaDashboardService.DiariosMes;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Card "Diários de bordo": sempre o mês anterior ao atual (horário de Brasília). */
class DiariosMesReferenciaTest {

    private static Clock em(String instanteUtc) {
        return Clock.fixed(Instant.parse(instanteUtc), ZoneOffset.UTC);
    }

    private static Veiculo veiculo(long id, boolean ativo) {
        Veiculo v = new Veiculo();
        v.setId(id);
        v.setAtivo(ativo);
        return v;
    }

    private static DiarioEntrega marca(Veiculo v, String mes, Boolean entregue) {
        DiarioEntrega e = new DiarioEntrega();
        e.setVeiculo(v);
        e.setMes(mes);
        e.setEntregue(entregue);
        return e;
    }

    @Test
    void dezembroMostraNovembro() {
        assertThat(FrotaDashboardService.mesReferenciaDiarios(em("2026-12-10T15:00:00Z"))).isEqualTo(YearMonth.of(2026, 11));
    }

    @Test
    void janeiroMostraDezembroDoAnoAnterior() {
        assertThat(FrotaDashboardService.mesReferenciaDiarios(em("2027-01-01T12:00:00Z"))).isEqualTo(YearMonth.of(2026, 12));
    }

    @Test
    void viradaDoMesSegueOHorarioDeBrasiliaENaoOUtc() {
        // 01/12 01:30 UTC = 30/11 22:30 em Brasília: ainda é novembro, então a referência é outubro
        assertThat(FrotaDashboardService.mesReferenciaDiarios(em("2026-12-01T01:30:00Z"))).isEqualTo(YearMonth.of(2026, 10));
    }

    @Test
    void contaSoOMesDeReferenciaESeparaFrotasSemMarcacao() {
        Veiculo a = veiculo(1, true), b = veiculo(2, true), c = veiculo(3, true), d = veiculo(4, true);
        Veiculo inativaComMarca = veiculo(5, false), inativaSemMarca = veiculo(6, false);
        Veiculo outroTipo = veiculo(7, true); // fora da lista de veículos (filtro de tipo)

        DiariosMes r = FrotaDashboardService.diariosDoMes(YearMonth.of(2026, 11),
                List.of(a, b, c, d, inativaComMarca, inativaSemMarca),
                List.of(marca(a, "2026-11", true), marca(b, "2026-11", false), marca(inativaComMarca, "2026-11", true),
                        marca(c, "2026-10", true), marca(c, "2026-12", false),   // outros meses: ignorados
                        marca(outroTipo, "2026-11", true),                       // outro tipo: ignorado
                        marca(d, "11/2026", true),                               // formato inválido: não casa
                        marca(d, "2026-11", null)));                             // sem valor: não conta

        assertThat(r.mes()).isEqualTo(YearMonth.of(2026, 11));
        assertThat(r.entregues()).isEqualTo(2);      // a + inativa que rodou no mês
        assertThat(r.naoEntregues()).isEqualTo(1);   // b
        assertThat(r.semRegistro()).isEqualTo(2);    // c e d (ativas); inativa sem marca não entra
    }

    @Test
    void mesSemRegistrosZeraEntreguesENaoEntregues() {
        DiariosMes r = FrotaDashboardService.diariosDoMes(YearMonth.of(2026, 11), List.of(veiculo(1, true)), List.of());
        assertThat(r.entregues()).isZero();
        assertThat(r.naoEntregues()).isZero();
        assertThat(r.semRegistro()).isEqualTo(1);
    }

    @Test
    void semFrotasTudoZero() {
        DiariosMes r = FrotaDashboardService.diariosDoMes(YearMonth.of(2026, 11), List.of(), List.of());
        assertThat(r.entregues() + r.naoEntregues() + r.semRegistro()).isZero();
    }
}
