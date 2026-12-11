package br.com.transjobes.epi.service.frota;

import br.com.transjobes.epi.dto.FrotaDTO.DiarioMensalLinha;
import br.com.transjobes.epi.dto.FrotaDTO.DiarioMensalRequest;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.frota.DiarioBordo;
import br.com.transjobes.epi.model.frota.TipoVeiculo;
import br.com.transjobes.epi.model.frota.Veiculo;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.repository.frota.DiarioBordoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Lançamento mensal do diário de bordo (grade do modelo Trans Jobes gravada em lote). */
@ExtendWith(MockitoExtension.class)
class DiarioBordoMensalTest {

    private static final YearMonth NOV = YearMonth.of(2025, 11);
    private static final LocalDate HOJE = LocalDate.of(2026, 12, 11);

    @Mock DiarioBordoRepository repo;
    @Mock VeiculoService veiculoService;
    @Mock FuncionarioRepository funcionarioRepo;
    @InjectMocks DiarioBordoService service;

    private Veiculo caminhao;

    @BeforeEach
    void setUp() {
        caminhao = veiculo(TipoVeiculo.VEICULO);
        lenient().when(veiculoService.obter(1L)).thenReturn(caminhao);
        lenient().when(repo.findFirstByVeiculoIdAndDataBeforeOrderByDataDescIdDesc(anyLong(), any())).thenReturn(Optional.empty());
    }

    private static Veiculo veiculo(TipoVeiculo tipo) {
        Veiculo v = new Veiculo();
        v.setId(1L);
        v.setFrotaNumero("12");
        v.setTipo(tipo);
        v.setAtivo(true);
        v.setMedidorAtual(1_000d);
        return v;
    }

    private static DiarioMensalLinha linha(Long id, int dia, Double saida, Double chegada) {
        return new DiarioMensalLinha(id, dia, saida, chegada, null, null, null, null);
    }

    private static DiarioBordo existente(long id, int dia) {
        DiarioBordo d = new DiarioBordo();
        d.setId(id);
        d.setData(NOV.atDay(dia));
        d.setMedidorSaida(900d);
        d.setMotoristaNome("Antigo");
        return d;
    }

    // ---------------------------------------------------------------- validação por linha

    @Test
    void chegadaMenorQueSaidaEhErro() {
        assertThat(DiarioBordoService.validarLinha(linha(null, 3, 100d, 90d), NOV, HOJE, caminhao, Map.of(), true))
                .contains("chegada não pode ser menor");
        assertThat(DiarioBordoService.validarLinha(linha(null, 3, 100d, 100d), NOV, HOJE, caminhao, Map.of(), true)).isNull();
    }

    @Test
    void maquinaUsaHorimetroELimiteDe24h() {
        Veiculo maquina = veiculo(TipoVeiculo.MAQUINA);
        assertThat(DiarioBordoService.validarLinha(linha(null, 3, 10d, 9d), NOV, HOJE, maquina, Map.of(), true))
                .contains("horímetro");
        assertThat(DiarioBordoService.validarLinha(linha(null, 3, 10d, 40d), NOV, HOJE, maquina, Map.of(), true))
                .contains("máx. 24 h");
    }

    @Test
    void diaInexistenteFuturoESemSaida() {
        YearMonth fev = YearMonth.of(2026, 2);
        assertThat(DiarioBordoService.validarLinha(linha(null, 30, 1d, 2d), fev, HOJE, caminhao, Map.of(), true))
                .contains("não existe em 02/2026");
        assertThat(DiarioBordoService.validarLinha(linha(null, 20, 1d, 2d), YearMonth.of(2026, 12), HOJE, caminhao, Map.of(), true))
                .isEqualTo("data futura");
        assertThat(DiarioBordoService.validarLinha(linha(null, 5, null, 120d), NOV, HOJE, caminhao, Map.of(), true))
                .contains("informe a saída");
    }

    @Test
    void linhaNovaExigeMotoristaNoCabecalho() {
        assertThat(DiarioBordoService.validarLinha(linha(null, 5, 1d, 2d), NOV, HOJE, caminhao, Map.of(), false))
                .contains("motorista");
    }

    @Test
    void idDeOutroMesOuFrotaEhRecusado() {
        assertThat(DiarioBordoService.validarLinha(linha(99L, 5, 1d, 2d), NOV, HOJE, caminhao, Map.of(), true))
                .contains("não pertence");
    }

    @Test
    void linhaSemConteudoNaoExigeNada() {
        assertThat(linha(null, 4, null, null).semConteudo()).isTrue();
        assertThat(new DiarioMensalLinha(null, 4, null, null, 0d, BigDecimal.ZERO, " ", "").semConteudo()).isTrue();
        assertThat(new DiarioMensalLinha(null, 4, null, null, 20d, null, null, null).semConteudo()).isFalse();
    }

    // ---------------------------------------------------------------- gravação em lote

    @Test
    @SuppressWarnings("unchecked")
    void gravaCriaAtualizaEExcluiDeUmaVez() {
        DiarioBordo dia1 = existente(10, 1);
        DiarioBordo dia2 = existente(11, 2);
        when(repo.buscar(NOV.atDay(1), NOV.atEndOfMonth(), 1L)).thenReturn(new ArrayList<>(List.of(dia1, dia2)), List.of(dia1));

        var req = new DiarioMensalRequest(1L, NOV.toString(), null, "Carlos", List.of(
                new DiarioMensalLinha(10L, 1, 1_000d, 1_080d, 50d, new BigDecimal("300.50"), "Carlos", "Obra A - terraplanagem"),
                linha(11L, 2, null, null),
                linha(null, 3, 1_080d, 1_150d)));

        var res = service.salvarMensal(req);

        assertThat(res.criados()).isEqualTo(1);
        assertThat(res.atualizados()).isEqualTo(1);
        assertThat(res.excluidos()).isEqualTo(1);
        verify(repo).delete(dia2);

        ArgumentCaptor<List<DiarioBordo>> salvos = ArgumentCaptor.forClass(List.class);
        verify(repo).saveAll(salvos.capture());
        assertThat(salvos.getValue()).hasSize(2);
        assertThat(dia1.getMedidorRetorno()).isEqualTo(1_080d);
        assertThat(dia1.getDestino()).isEqualTo("Obra A - terraplanagem");
        assertThat(dia1.getAssinatura()).isEqualTo("Carlos");
        assertThat(dia1.getMotoristaNome()).isEqualTo("Carlos");
        DiarioBordo novo = salvos.getValue().get(1);
        assertThat(novo.getData()).isEqualTo(NOV.atDay(3));
        assertThat(novo.getLitros()).isZero();
        assertThat(novo.getValorCombustivel()).isEqualByComparingTo("0");
        assertThat(caminhao.getMedidorAtual()).isEqualTo(1_150d);
        verify(veiculoService).marcarDiario(1L, "2025-11", true);
    }

    @Test
    void qualquerErroImpedeAGravacaoEApontaALinha() {
        when(repo.buscar(any(), any(), eq(1L))).thenReturn(List.of());
        var req = new DiarioMensalRequest(1L, NOV.toString(), null, "Carlos", List.of(
                linha(null, 1, 100d, 180d),
                linha(null, 2, 180d, 170d),
                linha(null, 31, 1d, 2d)));

        var ex = catchThrowableOfType(() -> service.salvarMensal(req), RegraNegocioException.class);

        assertThat(ex.getCampos()).containsOnlyKeys("linha-1", "linha-2");
        assertThat(ex.getCampos().get("linha-1")).startsWith("Dia 2:");
        assertThat(ex.getMessage()).startsWith("Confira 2 linhas.");
        verify(repo, never()).saveAll(any());
        verify(repo, never()).delete(any());
        verify(veiculoService, never()).marcarDiario(anyLong(), any(), eq(true));
    }

    @Test
    void mesFuturoEhRecusado() {
        var req = new DiarioMensalRequest(1L, "2099-01", null, "Carlos", List.of(linha(null, 1, 1d, 2d)));
        assertThat(catchThrowableOfType(() -> service.salvarMensal(req), RegraNegocioException.class))
                .hasMessageContaining("mês futuro");
    }

    @Test
    void consolidadosDoMesNaoEntramNaGrade() {
        DiarioBordo consolidado = existente(20, 30);
        consolidado.setOrigem("CONSOLIDADO");
        consolidado.setVeiculo(caminhao);
        DiarioBordo diario = existente(21, 5);
        diario.setVeiculo(caminhao);
        diario.setMedidorRetorno(950d);
        when(repo.buscar(NOV.atDay(1), NOV.atEndOfMonth(), 1L)).thenReturn(List.of(consolidado, diario));

        var mensal = service.mensal(1L, "2025-11");

        assertThat(mensal.lancamentos()).extracting("id").containsExactly(21L);
        assertThat(mensal.consolidados()).isEqualTo(1);
        assertThat(mensal.motorista()).isEqualTo("Antigo");
    }
}
