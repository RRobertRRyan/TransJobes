package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.EpiDTO;
import br.com.transjobes.epi.dto.FrotaDTO;
import br.com.transjobes.epi.dto.FuncionarioDTO;
import br.com.transjobes.epi.dto.MovimentacaoDTO;
import br.com.transjobes.epi.dto.PlanilhaDTO.AbaRoteada;
import br.com.transjobes.epi.dto.PlanilhaDTO.AnaliseMultipla;
import br.com.transjobes.epi.dto.PlanilhaDTO.ResumoDestino;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.model.frota.TipoVeiculo;
import br.com.transjobes.epi.model.frota.Veiculo;
import br.com.transjobes.epi.repository.EpiRepository;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.repository.MovimentacaoRepository;
import br.com.transjobes.epi.repository.UsuarioRepository;
import br.com.transjobes.epi.repository.frota.DiarioBordoRepository;
import br.com.transjobes.epi.repository.frota.DiarioEntregaRepository;
import br.com.transjobes.epi.repository.frota.OrdemServicoRepository;
import br.com.transjobes.epi.repository.frota.VeiculoRepository;
import br.com.transjobes.epi.service.EpiService;
import br.com.transjobes.epi.service.FuncionarioService;
import br.com.transjobes.epi.service.MovimentacaoService;
import br.com.transjobes.epi.service.frota.VeiculoService;
import jakarta.validation.Validation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static br.com.transjobes.epi.service.planilha.ImportacaoPlanilhaServiceTest.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ImportacaoMultiplaServiceTest {

    EpiRepository epiRepo = mock(EpiRepository.class);
    FuncionarioRepository funcRepo = mock(FuncionarioRepository.class);
    MovimentacaoRepository movRepo = mock(MovimentacaoRepository.class);
    UsuarioRepository usuarioRepo = mock(UsuarioRepository.class);
    EpiService epiService = mock(EpiService.class);
    FuncionarioService funcionarioService = mock(FuncionarioService.class);
    MovimentacaoService movService = mock(MovimentacaoService.class);
    VeiculoRepository veiculoRepo = mock(VeiculoRepository.class);
    VeiculoService veiculoService = mock(VeiculoService.class);
    PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    ImportacaoMultiplaService service;

    @BeforeEach
    void setUp() {
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        var importacao = new ImportacaoPlanilhaService(epiRepo, funcRepo, movRepo, usuarioRepo, epiService, funcionarioService,
                movService, veiculoRepo, veiculoService, Validation.buildDefaultValidatorFactory().getValidator(), txManager, 5, 5000);
        service = new ImportacaoMultiplaService(importacao, new ImportacaoFrotaService(veiculoRepo,
                mock(OrdemServicoRepository.class), mock(DiarioBordoRepository.class), mock(DiarioEntregaRepository.class)));

        Epi luva = new Epi();
        luva.setId(1L);
        luva.setCodigo("EPI-01");
        luva.setDescricao("Luva de Vaqueta");
        luva.setCategoria("Proteção das Mãos");
        luva.setValorUnitario(BigDecimal.ZERO);
        luva.setAtivo(true);
        when(epiRepo.findByAtivoTrueOrderByDescricaoAsc()).thenReturn(List.of(luva));
        when(epiRepo.findByCodigoIgnoreCase(anyString())).thenReturn(List.of());
        when(epiRepo.todosCodigos()).thenReturn(List.of("EPI-01", "48"));
        Epi disco = new Epi();
        disco.setId(77L);
        disco.setAtivo(true);
        when(epiRepo.findFirstByDescricaoIgnoreCase("Disco de corte 7pol")).thenReturn(Optional.of(disco));
        when(movRepo.existsByTipoAndEpiIdAndDocumentoIgnoreCase(TipoMovimentacao.ENTRADA, 1L, "999")).thenReturn(true);

        Funcionario joao = new Funcionario();
        joao.setId(5L);
        joao.setMatricula("900");
        joao.setNome("João Souza");
        joao.setCargo("Motorista");
        joao.setAtivo(true);
        when(funcRepo.findAll()).thenReturn(List.of(joao));
        when(funcRepo.findByMatricula(anyString())).thenReturn(Optional.empty());
        when(usuarioRepo.setoresDeEncarregados()).thenReturn(List.of("Equipe Inocência - MS"));

        Veiculo retro = new Veiculo();
        retro.setId(20L);
        retro.setFrotaNumero("F-20");
        retro.setTipo(TipoVeiculo.MAQUINA);
        retro.setEquipamento("Retroescavadeira");
        retro.setAtivo(true);
        retro.setIntervaloRevisao(250);
        retro.setValidadeRevisaoMeses(6);
        when(veiculoRepo.findFirstByFrotaNumeroIgnoreCase("F-20")).thenReturn(Optional.of(retro));
    }

    /** Uma planilha "de tudo": instruções, funcionários, recebimentos, compras, frota e um painel. */
    byte[] planilha() throws Exception {
        LocalDate d = LocalDate.of(2026, 11, 20);
        return xlsxAbas(
                "Instruções", linhas(l("Coluna", "Obrigatória"), l("Descrição", "Sim"), l("Categoria", "Não")),
                "Funcionários", linhas(
                        l("Cadastro de pessoal"),
                        l("Matrícula", "Nome", "CPF", "Função", "Equipe"),
                        l("1001", "Maria Silva", null, "Operadora", "equipe inocencia - ms"),
                        l(null, "joão  souza", "529.982.247-25", null, null),
                        l("1001", "MARIA SILVA", null, null, null),
                        l(null, "Fulano Novo", null, "Ajudante", null)),
                "Recebimentos", linhas(
                        l(null, null, "Controle Recebimento"),
                        l("Data_Recebimento", "Item", "Qtd_Solicitada", "Qtd_Recebida", "Numero_NF", "Valor_NF"),
                        l(d, "Disco de corte 7pol", 10d, 4d, 111d, 50d),
                        l(d, "luva de vaqueta", 2d, 2d, 222d, 30d),
                        l(d, "Luva de Vaqueta", 2d, 2d, 222d, 30d),
                        l(d, "Silicone PU", 1d, 1d, null, 10d),
                        l(d, "Luva de Vaqueta", 1d, 1d, 999d, 5d)),
                "Compras Diretas", linhas(
                        l("Data Compra", "Fornecedor", "Item/Descrição", "QTD", "Valor Total (R$)", "NF / Cupom"),
                        l(d, "Auto peças", "DISCO DE CORTE 7POL", 2d, 30d, 555d)),
                "Frota", linhas(
                        l("Frota nº", "Equipamento", "Placa", "Marca"),
                        l("F-10", "Caminhão basculante", "abc-1d23", "Volvo"),
                        l("F-20", "Retro", null, "JCB")),
                "Dashboard", linhas(l(null, "Indicadores"), l("SUM de Valor_NF", 823.87)));
    }

    static ResumoDestino destino(AnaliseMultipla a, String slug) {
        return a.destinos().stream().filter(d -> d.destino().equals(slug)).findFirst().orElseThrow();
    }

    static AbaRoteada aba(AnaliseMultipla a, String nome) {
        return a.abas().stream().filter(x -> x.nome().equals(nome)).findFirst().orElseThrow();
    }

    @Test
    void previaRoteiaCadaAbaEDivideOResumoPorDestino() throws Exception {
        AnaliseMultipla a = service.analisar("tudo.xlsx", planilha(), null, null, "estoque");
        assertThat(a.gravado()).isFalse();

        assertThat(aba(a, "Instruções").destinos()).isEmpty();
        assertThat(aba(a, "Instruções").motivo()).isEqualTo("aba de instruções");
        assertThat(aba(a, "Dashboard").destinos()).isEmpty();
        assertThat(aba(a, "Funcionários").destinos()).containsExactly("colaboradores");
        assertThat(aba(a, "Funcionários").linhaCabecalho()).isEqualTo(2);
        assertThat(aba(a, "Recebimentos").destinos()).containsExactly("estoque", "entradas");
        assertThat(aba(a, "Compras Diretas").destinos()).containsExactly("estoque", "entradas");
        assertThat(aba(a, "Frota").destinos()).containsExactly("veiculos");

        // Entradas mexem no saldo: vêm desmarcadas; os demais destinos detectados, marcados
        assertThat(a.destinos()).extracting(ResumoDestino::destino).containsExactly("colaboradores", "estoque", "entradas", "veiculos");
        assertThat(a.destinos()).extracting(ResumoDestino::selecionado).containsExactly(true, true, false, true);

        var col = destino(a, "colaboradores");
        assertThat(col.novos()).isEqualTo(1);           // Maria
        assertThat(col.complementados()).isEqualTo(1);  // João, achado pelo nome: ganha o CPF
        assertThat(col.consolidados()).isEqualTo(1);    // Maria repetida
        assertThat(col.erros()).extracting(e -> e.texto()).containsExactly(
                "Aba \"Funcionários\", linha 6: colaborador não encontrado no cadastro; para cadastrar informe Matrícula");

        var est = destino(a, "estoque");
        assertThat(est.abas()).containsExactly("Recebimentos", "Compras Diretas");
        assertThat(est.novos()).isEqualTo(2);           // disco e silicone
        assertThat(est.complementados()).isEqualTo(1);  // luva: valor zerado
        assertThat(est.consolidados()).isEqualTo(3);    // luva ×2 e o disco da outra aba

        var ent = destino(a, "entradas");
        assertThat(ent.novos()).isEqualTo(3);           // disco (NF 111), luva (NF 222), disco (NF 555)
        assertThat(ent.consolidados()).isEqualTo(1);    // luva NF 222 repetida
        assertThat(ent.ignoradas()).isEqualTo(2);       // silicone sem NF e luva NF 999 já lançada
        assertThat(ent.erros()).isEmpty();

        var vei = destino(a, "veiculos");
        assertThat(vei.novos()).isEqualTo(1);
        assertThat(vei.complementados()).isEqualTo(1);

        verifyNoInteractions(epiService, funcionarioService, movService, veiculoService);
    }

    @Test
    void importaOsDestinosMarcadosNaOrdemCertaSemDuplicar() throws Exception {
        AnaliseMultipla a = service.importar("tudo.xlsx", planilha(), List.of("colaboradores", "estoque", "entradas", "veiculos"), null, null);
        assertThat(a.gravado()).isTrue();

        var func = ArgumentCaptor.forClass(FuncionarioDTO.Request.class);
        verify(funcionarioService).criar(func.capture());
        assertThat(func.getValue().setor()).isEqualTo("Equipe Inocência - MS");
        verify(funcionarioService).atualizar(eq(5L), argThat(r -> "529.982.247-25".equals(r.cpf())
                && r.nome().equals("João Souza") && r.cargo().equals("Motorista") && r.ativo()));

        var itens = ArgumentCaptor.forClass(EpiDTO.Request.class);
        verify(epiService, times(2)).criar(itens.capture());
        assertThat(itens.getAllValues()).extracting(EpiDTO.Request::descricao).containsExactly("Disco de corte 7pol", "Silicone PU");
        assertThat(itens.getAllValues().get(0).valorUnitario()).isEqualByComparingTo("12.50");
        verify(epiService).atualizar(eq(1L), argThat(r -> r.valorUnitario().compareTo(new BigDecimal("15.00")) == 0));

        var ent = ArgumentCaptor.forClass(MovimentacaoDTO.Request.class);
        verify(movService, times(3)).criar(ent.capture());
        assertThat(ent.getAllValues()).extracting(MovimentacaoDTO.Request::documento).containsExactly("111", "222", "555");
        assertThat(ent.getAllValues()).extracting(MovimentacaoDTO.Request::epiId).containsExactly(77L, 1L, 77L);
        assertThat(ent.getAllValues().get(2).valorUnitario()).isEqualByComparingTo("15.00");
        assertThat(ent.getAllValues().get(2).fornecedor()).isEqualTo("Auto peças");

        // o item é criado antes da entrada dele
        InOrder ordem = inOrder(funcionarioService, epiService, movService, veiculoService);
        ordem.verify(funcionarioService).criar(any());
        ordem.verify(epiService).criar(argThat(r -> r.descricao().equals("Disco de corte 7pol")));
        ordem.verify(movService, atLeastOnce()).criar(any());
        ordem.verify(veiculoService).criar(any());

        verify(veiculoService).criar(argThat(r -> r.frotaNumero().equals("F-10") && r.placa().equals("ABC1D23")
                && r.tipo() == TipoVeiculo.VEICULO));
        verify(veiculoService).atualizar(eq(20L), argThat(r -> "JCB".equals(r.marca()) && r.equipamento().equals("Retroescavadeira")));
        verify(txManager).commit(any());
    }

    @Test
    void entradasSemOEstoqueMarcadoNaoAchamItensNovos() throws Exception {
        AnaliseMultipla a = service.analisar("tudo.xlsx", planilha(), List.of("entradas"), null, null);
        var ent = destino(a, "entradas");
        assertThat(ent.novos()).isEqualTo(1); // só a luva, que já existe
        assertThat(ent.erros()).extracting(e -> e.mensagem()).allMatch(m -> m.contains("marque o destino Estoque"));
        assertThat(ent.erros()).hasSize(2);
    }

    @Test
    void escolhaDoUsuarioIgnoraOuRedirecionaAbas() throws Exception {
        AnaliseMultipla a = service.analisar("tudo.xlsx", planilha(), null,
                Map.of("Recebimentos", List.of(), "Compras Diretas", List.of("estoque")), null);
        assertThat(aba(a, "Recebimentos").destinos()).isEmpty();
        assertThat(aba(a, "Recebimentos").motivo()).isEqualTo("ignorada por escolha sua");
        assertThat(aba(a, "Compras Diretas").destinos()).containsExactly("estoque");
        assertThat(aba(a, "Compras Diretas").detectados()).containsExactly("estoque", "entradas");
        assertThat(a.destinos()).extracting(ResumoDestino::destino).doesNotContain("entradas");
        assertThat(destino(a, "estoque").novos()).isEqualTo(1);
    }

    @Test
    void nadaMarcadoOuNadaReconhecido() throws Exception {
        assertThatThrownBy(() -> service.importar("tudo.xlsx", planilha(), List.of(), null, null))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("Nada a importar");
        byte[] painel = xlsxAbas("Painel", linhas(l("Total", "Mês"), l(10d, "jan")));
        assertThatThrownBy(() -> service.analisar("p.xlsx", painel, null, null, null))
                .hasMessageContaining("Nenhuma aba do arquivo tem colunas reconhecidas");
        verifyNoInteractions(epiService, funcionarioService, movService, veiculoService);
    }

    @Test
    void planilhaModeloDeColaboradoresContinuaAtualizandoPelaMatricula() throws Exception {
        var existente = new Funcionario();
        existente.setId(9L);
        existente.setAtivo(true);
        when(funcRepo.findByMatricula("1002")).thenReturn(Optional.of(existente));
        byte[] modelo = xlsxAbas("Colaboradores", linhas(
                l("Matrícula *", "Nome *", "Cargo *", "Setor / equipe"),
                l("1002", "Ana Nova", "Supervisora", null)));
        AnaliseMultipla a = service.importar("c.xlsx", modelo, null, null, "colaboradores");
        assertThat(destino(a, "colaboradores").atualizados()).isEqualTo(1);
        verify(funcionarioService).atualizar(eq(9L), argThat(r -> r.nome().equals("Ana Nova") && r.cargo().equals("Supervisora")));
    }

    @Test
    void veiculoSemPlacaNemTipoViraMaquinaEVeiculoSemPlacaEhErro() throws Exception {
        byte[] frota = xlsxAbas("Frota", linhas(
                l("Frota", "Equipamento", "Tipo"),
                l("M-1", "Rolo compactador", null),
                l("V-1", "Caminhonete", "Veículo")));
        AnaliseMultipla a = service.importar("f.xlsx", frota, null, null, null);
        verify(veiculoService).criar(argThat((FrotaDTO.VeiculoRequest r) -> r.frotaNumero().equals("M-1") && r.tipo() == TipoVeiculo.MAQUINA));
        assertThat(destino(a, "veiculos").erros()).extracting(e -> e.mensagem())
                .containsExactly("informe a placa do veículo (ou o tipo Máquina)");
    }
}
