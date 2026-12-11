package br.com.transjobes.epi.service;

import br.com.transjobes.epi.dto.DashboardDTO.ItemRanking;
import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.Movimentacao;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FuncaoBaseTest {

    @ParameterizedTest(name = "\"{0}\" -> \"{1}\"")
    @CsvSource(delimiter = '|', value = {
            "Motorista SR|Motorista",
            "Motorista PL|Motorista",
            "Motorista JR|Motorista",
            "Motorista Jr.|Motorista",
            "Motorista|Motorista",
            "Operador de Máquinas SR|Operador de Máquinas",
            "Operador de maquinas JR|Operador de maquinas",
            "Operador de Máquinas - Pleno|Operador de Máquinas",
            "Mecânico (Sênior)|Mecânico",
            "Auxiliar Junior|Auxiliar",
            "Analista III|Analista",
            "Analista Nível 2|Analista",
            "Motorista SR e Operador JR|Motorista e Operador",
            "'  Motorista   SR '|Motorista",
            "Sênior|Sênior",
    })
    void removeNivelMantendoGrafia(String cargo, String esperado) {
        assertThat(FuncaoBase.semNivel(cargo)).isEqualTo(esperado);
    }

    @Test
    void niveisCaixaEAcentosTemAMesmaChave() {
        assertThat(FuncaoBase.chave("Operador de Máquinas SR"))
                .isEqualTo(FuncaoBase.chave("operador de maquinas jr"))
                .isEqualTo(FuncaoBase.chave("OPERADOR  DE MÁQUINAS"))
                .isEqualTo("operador maquinas");
    }

    @Test
    void palavrasQueContemNiveisNaoSaoCortadas() {
        assertThat(FuncaoBase.semNivel("Supervisor")).isEqualTo("Supervisor");
        assertThat(FuncaoBase.semNivel("Plantonista")).isEqualTo("Plantonista");
        assertThat(FuncaoBase.semNivel("Inspetor")).isEqualTo("Inspetor");
    }

    @Test
    void vazioENaoInformadoViramNaoInformado() {
        assertThat(FuncaoBase.de(null).nome()).isEqualTo(FuncaoBase.NAO_INFORMADO);
        assertThat(FuncaoBase.de("   ").nome()).isEqualTo(FuncaoBase.NAO_INFORMADO);
        assertThat(FuncaoBase.de("não informado").nome()).isEqualTo(FuncaoBase.NAO_INFORMADO);
        assertThat(FuncaoBase.chave(null)).isEqualTo(FuncaoBase.chave("Não informado"));
    }

    @Test
    void funcaoCombinadaFicaSeparadaENormalizada() {
        var combinada = FuncaoBase.de("Motorista/Operador");
        assertThat(combinada.nome()).isEqualTo("Motorista e Operador");
        assertThat(combinada.chave()).isEqualTo(FuncaoBase.de("Motorista e Operador JR").chave())
                .isNotEqualTo(FuncaoBase.de("Motorista").chave());
    }

    @Test
    void acentosCorrompidosSaoConsertados() {
        // dupla e simples conversão UTF-8 -> Windows-1252
        assertThat(FuncaoBase.de("NÃƒÂ£o informado").nome()).isEqualTo(FuncaoBase.NAO_INFORMADO);
        assertThat(FuncaoBase.de("Operador de MÃƒÂ¡quinas PL").chave()).isEqualTo(FuncaoBase.chave("Operador de Máquinas"));
        assertThat(FuncaoBase.semNivel("Operador de MÃ¡quinas SR")).isEqualTo("Operador de Máquinas");
        // texto já correto ou que só parece corrompido fica como está
        assertThat(FuncaoBase.consertarAcentos("Operador de Máquinas")).isEqualTo("Operador de Máquinas");
        assertThat(FuncaoBase.consertarAcentos("Ã")).isEqualTo("Ã");
    }

    @Test
    void cargosSoComNivelNaoSeMisturam() {
        assertThat(FuncaoBase.chave("Sênior")).isNotEqualTo(FuncaoBase.chave("JR"));
    }

    @Test
    void somaPorFuncaoSemPerderNemDuplicarValores() {
        var entregas = List.of(
                entrega("Motorista SR", 2, "100.00"),
                entrega("Motorista PL", 1, "50.00"),
                entrega("Motorista JR", 3, "30.00"),
                entrega("Motorista", 1, "20.00"),
                entrega("Operador de Máquinas SR", 1, "80.00"),
                entrega("Operador de maquinas JR", 1, "40.00"),
                entrega("Motorista e Operador", 1, "60.00"),
                entrega(null, 1, "10.00"),
                entrega("Não informado", 1, "5.00"));

        List<ItemRanking> itens = DashboardService.custoPorFuncao(entregas);

        assertThat(itens).extracting(ItemRanking::nome).containsExactly(
                "Motorista", "Operador de Máquinas", "Motorista e Operador", FuncaoBase.NAO_INFORMADO);
        assertThat(itens).extracting(ItemRanking::valor).containsExactly(
                new BigDecimal("200.00"), new BigDecimal("120.00"), new BigDecimal("60.00"), new BigDecimal("15.00"));
        assertThat(itens).extracting(ItemRanking::quantidade).containsExactly(7L, 2L, 1L, 2L);
        assertThat(itens.stream().map(ItemRanking::valor).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("395.00");
    }

    @Test
    void naoLimitaANumeroDeFuncoes() {
        var entregas = java.util.stream.IntStream.rangeClosed(1, 15)
                .mapToObj(i -> entrega("Cargo" + i, 1, "1.00"))
                .toList();
        assertThat(DashboardService.custoPorFuncao(entregas)).hasSize(15);
    }

    private static Movimentacao entrega(String cargo, int quantidade, String valor) {
        var f = new Funcionario();
        f.setCargo(cargo);
        var m = new Movimentacao();
        m.setFuncionario(f);
        m.setQuantidade(quantidade);
        m.setValorTotal(new BigDecimal(valor));
        return m;
    }
}
