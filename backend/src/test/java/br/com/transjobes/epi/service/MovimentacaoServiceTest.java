package br.com.transjobes.epi.service;

import br.com.transjobes.epi.dto.MovimentacaoDTO;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.repository.MovimentacaoRepository;
import br.com.transjobes.epi.repository.UsuarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MovimentacaoServiceTest {

    @Mock MovimentacaoRepository repo;
    @Mock EpiService epiService;
    @Mock FuncionarioService funcionarioService;
    @Mock UsuarioRepository usuarioRepo;
    @InjectMocks MovimentacaoService service;

    Epi luva;
    Funcionario joao;

    @BeforeEach
    void setUp() {
        luva = new Epi();
        luva.setId(1L);
        luva.setCodigo("14");
        luva.setDescricao("Luva Anti-Impacto");
        luva.setValorUnitario(new BigDecimal("175.88"));
        luva.setSaldoAtual(2);

        joao = new Funcionario();
        joao.setId(10L);
        joao.setNome("João Belo Alves Junior");
        joao.setAtivo(true);

        when(epiService.obter(1L)).thenReturn(luva);
    }

    @Test
    void entregaSubtraiSaldoEUsaPrecoDoCadastro() {
        when(funcionarioService.obter(10L)).thenReturn(joao);
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var resp = service.criar(new MovimentacaoDTO.Request(LocalDate.now(), TipoMovimentacao.ENTREGA,
                1L, 10L, 1, null, null, null, null));

        assertThat(luva.getSaldoAtual()).isEqualTo(1);
        assertThat(resp.valorUnitario()).isEqualByComparingTo("175.88");
    }

    @Test
    void entregaSemSaldoEhBloqueada() {
        when(funcionarioService.obter(10L)).thenReturn(joao);

        assertThatThrownBy(() -> service.criar(new MovimentacaoDTO.Request(LocalDate.now(),
                TipoMovimentacao.ENTREGA, 1L, 10L, 5, null, null, null, null)))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessageContaining("Saldo insuficiente");
        assertThat(luva.getSaldoAtual()).isEqualTo(2);
    }

    @Test
    void entregaExigeRequisitante() {
        assertThatThrownBy(() -> service.criar(new MovimentacaoDTO.Request(LocalDate.now(),
                TipoMovimentacao.ENTREGA, 1L, null, 1, null, null, null, null)))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessageContaining("requisitante");
    }

    @Test
    void baixaNaoAlteraSaldo() {
        when(funcionarioService.obter(10L)).thenReturn(joao);
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.criar(new MovimentacaoDTO.Request(LocalDate.now(), TipoMovimentacao.BAIXA,
                1L, 10L, 1, null, null, null, "Luva rasgada"));

        assertThat(luva.getSaldoAtual()).isEqualTo(2);
    }
}
