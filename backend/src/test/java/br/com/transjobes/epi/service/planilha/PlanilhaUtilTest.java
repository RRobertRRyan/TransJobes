package br.com.transjobes.epi.service.planilha;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlanilhaUtilTest {

    @Test
    void exportacaoNeutralizaTextoQueVirariaFormula() {
        assertThat(PlanilhaUtil.sanitizarExportacao("=HYPERLINK(\"http://x\",\"y\")")).isEqualTo("'=HYPERLINK(\"http://x\",\"y\")");
        assertThat(PlanilhaUtil.sanitizarExportacao("+5511999")).isEqualTo("'+5511999");
        assertThat(PlanilhaUtil.sanitizarExportacao("-2+3")).isEqualTo("'-2+3");
        assertThat(PlanilhaUtil.sanitizarExportacao("@SUM(A1)")).isEqualTo("'@SUM(A1)");
        assertThat(PlanilhaUtil.sanitizarExportacao("\tcmd")).isEqualTo("'\tcmd");
        assertThat(PlanilhaUtil.sanitizarExportacao("Luva de vaqueta")).isEqualTo("Luva de vaqueta");
        assertThat(PlanilhaUtil.sanitizarExportacao("a=b")).isEqualTo("a=b");
        assertThat(PlanilhaUtil.sanitizarExportacao(null)).isNull();
    }

    @Test
    void importacaoRemoveGatilhosDeFormulaDoInicio() {
        assertThat(PlanilhaUtil.neutralizarImportacao("=cmd|' /C calc'!A0")).isEqualTo("cmd|' /C calc'!A0");
        assertThat(PlanilhaUtil.neutralizarImportacao("@@+-= Fornecedor X")).isEqualTo("Fornecedor X");
        assertThat(PlanilhaUtil.neutralizarImportacao("'=1+1")).isEqualTo("1+1"); // reimportação do que exportamos
        assertThat(PlanilhaUtil.neutralizarImportacao("===")).isNull();
        assertThat(PlanilhaUtil.neutralizarImportacao("Normal")).isEqualTo("Normal");
    }

    @Test
    void numerosEmFormatoBrasileiroEInternacional() {
        assertThat(PlanilhaUtil.numero("R$ 1.234,56")).isEqualByComparingTo("1234.56");
        assertThat(PlanilhaUtil.numero("12,9")).isEqualByComparingTo("12.9");
        assertThat(PlanilhaUtil.numero("12.50")).isEqualByComparingTo("12.50");
        assertThat(PlanilhaUtil.numero("1.500")).isEqualByComparingTo("1500");
        assertThat(PlanilhaUtil.numero("1,234.56")).isEqualByComparingTo("1234.56");
        assertThat(PlanilhaUtil.numero(17.5d)).isEqualByComparingTo("17.5");
        assertThat(PlanilhaUtil.numero("-3")).isEqualByComparingTo("-3");
        assertThatThrownBy(() -> PlanilhaUtil.numero("abc")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlanilhaUtil.numero("12a")).isInstanceOf(IllegalArgumentException.class);
        assertThat(PlanilhaUtil.numero("  ")).isNull();
    }

    @Test
    void inteiroRecusaFracao() {
        assertThat(PlanilhaUtil.inteiro(10d)).isEqualTo(10);
        assertThat(PlanilhaUtil.inteiro("10,0")).isEqualTo(10);
        assertThatThrownBy(() -> PlanilhaUtil.inteiro("10,5")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void datasDeCelulaSerieETexto() {
        assertThat(PlanilhaUtil.data(LocalDateTime.of(2026, 3, 5, 0, 0))).isEqualTo(LocalDate.of(2026, 3, 5));
        assertThat(PlanilhaUtil.data(46086d)).isEqualTo(LocalDate.of(2026, 3, 5)); // número de série do Excel
        assertThat(PlanilhaUtil.data("05/03/2026")).isEqualTo(LocalDate.of(2026, 3, 5));
        assertThat(PlanilhaUtil.data("5/3/2026")).isEqualTo(LocalDate.of(2026, 3, 5));
        assertThat(PlanilhaUtil.data("2026-03-05")).isEqualTo(LocalDate.of(2026, 3, 5));
        assertThatThrownBy(() -> PlanilhaUtil.data("31/02/2026")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlanilhaUtil.data("amanhã")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void textoDeCelulaNumericaSemCasaDecimal() {
        assertThat(PlanilhaUtil.texto(1001d)).isEqualTo("1001");
        assertThat(PlanilhaUtil.texto(12.5d)).isEqualTo("12.5");
        assertThat(PlanilhaUtil.texto("  EPI-01 ")).isEqualTo("EPI-01");
        assertThat(PlanilhaUtil.texto(true)).isEqualTo("Sim");
    }

    @Test
    void booleanos() {
        assertThat(PlanilhaUtil.booleano("Não")).isFalse();
        assertThat(PlanilhaUtil.booleano("sim")).isTrue();
        assertThat(PlanilhaUtil.booleano("INATIVO")).isFalse();
        assertThat(PlanilhaUtil.booleano(1d)).isTrue();
        assertThatThrownBy(() -> PlanilhaUtil.booleano("talvez")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cpfComDigitosVerificadores() {
        assertThat(PlanilhaUtil.cpfValido("52998224725")).isTrue();
        assertThat(PlanilhaUtil.cpfValido("52998224724")).isFalse();
        assertThat(PlanilhaUtil.cpfValido("11111111111")).isFalse();
        // digitado como número no Excel: perde o zero da esquerda e é completado
        assertThat(PlanilhaUtil.digitosCpf(1234567890d)).isEqualTo("01234567890");
        assertThat(PlanilhaUtil.formatarCpf("52998224725")).isEqualTo("529.982.247-25");
    }

    @Test
    void cabecalhoNormalizado() {
        assertThat(PlanilhaUtil.normalizar("Valor unitário (R$) *")).isEqualTo(PlanilhaUtil.normalizar("valor unitario r$"));
        assertThat(new BigDecimal("1")).isNotNull();
    }
}
