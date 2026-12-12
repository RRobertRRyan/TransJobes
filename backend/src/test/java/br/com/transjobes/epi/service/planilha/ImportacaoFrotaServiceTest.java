package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.FrotaDTO;
import br.com.transjobes.epi.dto.PlanilhaDTO.AbaRoteada;
import br.com.transjobes.epi.dto.PlanilhaDTO.AnaliseMultipla;
import br.com.transjobes.epi.dto.PlanilhaDTO.ResumoDestino;
import br.com.transjobes.epi.model.frota.DiarioBordo;
import br.com.transjobes.epi.model.frota.DiarioEntrega;
import br.com.transjobes.epi.model.frota.OrdemServico;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.LocalDate;
import java.util.*;

import static br.com.transjobes.epi.service.planilha.ImportacaoPlanilhaServiceTest.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Planilha de gestão de frotas pela importação com vários destinos: OS, diário de bordo, revisões e entregas. */
class ImportacaoFrotaServiceTest {

    VeiculoRepository veiculoRepo = mock(VeiculoRepository.class);
    VeiculoService veiculoService = mock(VeiculoService.class);
    OrdemServicoRepository osRepo = mock(OrdemServicoRepository.class);
    DiarioBordoRepository diarioRepo = mock(DiarioBordoRepository.class);
    DiarioEntregaRepository entregaRepo = mock(DiarioEntregaRepository.class);
    PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    ImportacaoMultiplaService service;

    /** Frota cadastrada (findAll devolve esta lista, que cresce quando a importação cria um veículo). */
    final List<Veiculo> frota = new ArrayList<>();
    Veiculo caminhao, escavadeira;

    @BeforeEach
    void setUp() {
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        var importacao = new ImportacaoPlanilhaService(mock(EpiRepository.class), mock(FuncionarioRepository.class),
                mock(MovimentacaoRepository.class), mock(UsuarioRepository.class), mock(EpiService.class),
                mock(FuncionarioService.class), mock(MovimentacaoService.class), veiculoRepo, veiculoService,
                Validation.buildDefaultValidatorFactory().getValidator(), txManager, 20, 20000);
        service = new ImportacaoMultiplaService(importacao, new ImportacaoFrotaService(veiculoRepo, osRepo, diarioRepo, entregaRepo));

        caminhao = veiculo(4L, "4", TipoVeiculo.VEICULO, "Caminhão Cabine Suplementar");
        caminhao.setPlaca("QBQ6770");
        caminhao.setMedidorAtual(40_000d);
        caminhao.setDataUltimaRevisao(LocalDate.of(2025, 6, 10));
        caminhao.setMedidorUltimaRevisao(25_500d);
        escavadeira = veiculo(23L, "23", TipoVeiculo.MAQUINA, "Escavadeira Hidráulica");
        escavadeira.setMedidorAtual(9_000d);
        frota.addAll(List.of(caminhao, escavadeira));
        when(veiculoRepo.findAll()).thenAnswer(i -> new ArrayList<>(frota));
        when(veiculoRepo.findFirstByFrotaNumeroIgnoreCase(any())).thenAnswer(i -> frota.stream()
                .filter(v -> v.getFrotaNumero().equalsIgnoreCase(i.getArgument(0))).findFirst());
        when(veiculoRepo.existsByPlacaIgnoreCaseAndIdNot(any(), any())).thenReturn(false);
        // criar um veículo o põe no cadastro (como o save dentro da transação)
        when(veiculoService.criar(any())).thenAnswer(i -> {
            FrotaDTO.VeiculoRequest r = i.getArgument(0);
            Veiculo v = veiculo(100L + frota.size(), r.frotaNumero(), r.tipo(), r.equipamento());
            v.setAtivo(r.ativo());
            frota.add(v);
            return null;
        });

        OrdemServico aberta = new OrdemServico();
        aberta.setId(9L);
        aberta.setNumero(55);
        aberta.setDescricao("Aferição Tacógrafo vencido");
        aberta.setStatus(OrdemServico.Status.PENDENTE);
        aberta.setDataAbertura(LocalDate.of(2025, 11, 6));
        OrdemServico outra = new OrdemServico();
        outra.setId(10L);
        outra.setNumero(96);
        outra.setDescricao("Insufilm");
        outra.setStatus(OrdemServico.Status.PENDENTE);
        when(osRepo.findAll()).thenReturn(List.of(aberta, outra));
        when(osRepo.findById(9L)).thenReturn(Optional.of(aberta));

        // diário: um lançamento do caminhão já existe; março/2026 da escavadeira tem o resumo consolidado
        when(diarioRepo.chavesImportacao()).thenReturn(List.of(
                new Object[]{4L, LocalDate.of(2026, 2, 2), 40_000d, "DIARIO"},
                new Object[]{23L, LocalDate.of(2026, 3, 31), 8_700d, "CONSOLIDADO"}));
        when(entregaRepo.marcacoesImportacao()).thenReturn(List.of(
                new Object[]{4L, "2026-01", false}, new Object[]{4L, "2026-02", true}));
        when(entregaRepo.findByVeiculoIdAndMes(any(), any())).thenReturn(Optional.empty());
    }

    static Veiculo veiculo(Long id, String frota, TipoVeiculo tipo, String equipamento) {
        Veiculo v = new Veiculo();
        v.setId(id);
        v.setFrotaNumero(frota);
        v.setTipo(tipo);
        v.setEquipamento(equipamento);
        v.setAtivo(true);
        v.setIntervaloRevisao(tipo == TipoVeiculo.VEICULO ? 10_000 : 250);
        v.setValidadeRevisaoMeses(6);
        return v;
    }

    /** Recorte da planilha "GESTÃO DE FROTAS": painel, OS, cadastro com a grade mensal, diário e revisões. */
    byte[] gestaoDeFrotas() throws Exception {
        LocalDate jan = LocalDate.of(2026, 1, 1), fev = LocalDate.of(2026, 2, 1), futuro = LocalDate.of(2099, 1, 1);
        return xlsxAbas(
                "Dashboard", linhas(l(" "), l(" ", null, null, null, null, "Transjobes · Indicadores de Frota & OS")),
                "Controle de O.S", linhas(
                        l("cON", null, null, null, "Controle de Abertura/Fechamento O.S"),
                        l("ID OS", "Data Abertura", "Dias Aberto", "Solicitante", "Descrição do Serviço", "Frota", "Status",
                                "Prioridade", "Data Conclusão", "Observações"),
                        l(201d, LocalDate.of(2026, 5, 29), 19d, "Luiz Felipe", "Trocar a bateria", "F-04", "Finalizado", null,
                                LocalDate.of(2026, 6, 17)),
                        l(202d, LocalDate.of(2026, 6, 1), 3d, "Luiz Felipe", "Confeccionar pés de bandeira", "Almoxarifado", "Pendente"),
                        l(203d, LocalDate.of(2026, 6, 2), 0d, "Holmes", "Lameiro direito", "F-23", "Finalizado", "Prioridade 2"),
                        l(203d, LocalDate.of(2026, 6, 3), 0d, "Holmes", "Outro serviço com o mesmo número", "F-23", "Pendente"),
                        l(55d, LocalDate.of(2025, 11, 6), 400d, "Luiz Felipe", "Afericao Tacografo Vencido", "F-04", "Finalizado",
                                "Prioridade 3", LocalDate.of(2026, 1, 10)),
                        l(96d, LocalDate.of(2026, 4, 7), 0d, "Holmes", "Ar condicionado parou", "F-04", "Pendente"),
                        l(204d, LocalDate.of(2026, 7, 1), 0d, "Ana", "Revisão geral", "F-88", "Pendente")),
                "TB_Veiculos", linhas(
                        l(null, null, null, "Cadastro Veículos"),
                        l("Status", "FROTA Nº", "Equipamento", "Marca", "Modelo", "Ano Fab", "Placa", jan, fev, futuro),
                        l("Ativo", 4d, "Caminhão Cabine Suplementar", "Ford", "816", 2015d, "QBQ6770", "Entregue", "Entregue", "Entregue"),
                        l("Ativo", 88d, "Strada pick up", "Fiat", null, "2019/20", "DVB1D72", "Não entregue")),
                "Diário de Bordo", linhas(
                        l(null, null, null, null, "Diario de Bordo"),
                        l("Data do Movimento", "Tipo (Veículo/Máquina)", "Frota Nº", "Equipamento", "Marca", "Modelo", "Placa",
                                "Motorista/Operador", "KM Inicial", "KM Final", "Lts", "Valor R$", "Observações"),
                        l(LocalDate.of(2026, 2, 2), "Veículo", 4d, "Caminhão", "Ford", "816", "QBQ6770", "Osmar", 40_000d, 40_120d),
                        l(LocalDate.of(2026, 2, 3), "Veículo", 4d, "Caminhão", "Ford", "816", "QBQ6770", "Osmar", 40_120d, 40_400d, 50d, 320.5d),
                        l(LocalDate.of(2026, 2, 3), "Veículo", 4d, "Caminhão", "Ford", "816", "QBQ6770", "Osmar", 40_120d, 40_400d, 50d, 320.5d),
                        l(LocalDate.of(2026, 2, 4), "Veículo", 4d, "Caminhão", "Ford", "816", "QBQ6770", "Osmar", 40_400d, 4_050d),
                        l(LocalDate.of(2026, 3, 10), "Máquina", 23d, "Escavadeira", "Hyundai", "R140LC", null, "João", 8_700d, 8_708d),
                        // horímetro em outra escala num lançamento antigo: não pode virar o horímetro atual
                        l(LocalDate.of(2026, 4, 5), "Máquina", 23d, "Escavadeira", "Hyundai", "R140LC", null, "João", 84_258d),
                        l(LocalDate.of(2026, 4, 10), "Máquina", 23d, "Escavadeira", "Hyundai", "R140LC", null, "João", 9_000d, 9_008d),
                        l(LocalDate.of(2026, 4, 11), "Máquina", 23d, "Escavadeira", "Hyundai", "R140LC", null, "João", 9_008d, 9_016.5d),
                        l(LocalDate.of(2026, 4, 12), "Veículo", 88d, "Strada", "Fiat", null, "DVB1D72", "Ana", 15_000d, 15_080d),
                        l(null, null, null, null, null, null, null, null, null, null, null, null, null)),
                "Consumo Veículo ", linhas(
                        l(null, null, null, null, "Relatorio de Consumo/Veículos"),
                        l("Frota Nº", "Mês", "KM INICIAL", "KM FINAL", "TOTAL KM", "LTS COMB"),
                        l(4d, jan, 39_000d, 40_000d, 1_000d, 200d)),
                "Revisão-VEÍCULOS", linhas(
                        l(null, "Revisao Preventiva - Veiculos"),
                        l("FROTA", "EQUIPAMENTO", "MARCA", "MODELO", "DATA ULTIMA REVISAO", "KM ULTIMA REVISÃO", "KM ATUAL",
                                "KM PROXIMA REVISÃO", "VALIDADE DA ULTIMA REVISAO", "Parametro (Km)", "Status", "Parametro (Dias)"),
                        l(4d, "Caminhão", "Ford", "816", LocalDate.of(2026, 11, 10), 40_500d, 40_517d, 50_500d, null, 10_000d, "OK", 180d),
                        l(23d, "Escavadeira", "Hyundai", "R140LC", LocalDate.of(2025, 1, 1), 8_000d, 8_500d, null, null, 250d, "VENCIDO", 180d)));
    }

    static ResumoDestino destino(AnaliseMultipla a, String slug) {
        return a.destinos().stream().filter(d -> d.destino().equals(slug)).findFirst().orElseThrow();
    }

    static AbaRoteada aba(AnaliseMultipla a, String nome) {
        return a.abas().stream().filter(x -> x.nome().equals(nome)).findFirst().orElseThrow();
    }

    @Test
    void cadaAbaDaPlanilhaDeFrotasVaiParaOSeuDestino() throws Exception {
        AnaliseMultipla a = service.analisar("gestao.xlsx", gestaoDeFrotas(), null, null, "veiculos");

        assertThat(aba(a, "Controle de O.S").destinos()).containsExactly("ordens-servico");
        assertThat(aba(a, "TB_Veiculos").destinos()).containsExactly("veiculos", "entregas-diario");
        // o diário e as revisões têm equipamento/marca/modelo, mas não são cadastro de veículos
        assertThat(aba(a, "Diário de Bordo").destinos()).containsExactly("diario-bordo");
        assertThat(aba(a, "Revisão-VEÍCULOS").destinos()).containsExactly("revisoes");
        assertThat(aba(a, "Consumo Veículo ").destinos()).isEmpty();
        assertThat(aba(a, "Dashboard").destinos()).isEmpty();
        assertThat(a.destinos()).extracting(ResumoDestino::destino)
                .containsExactly("veiculos", "ordens-servico", "diario-bordo", "revisoes", "entregas-diario");
        assertThat(a.destinos()).allMatch(ResumoDestino::selecionado);
        assertThat(a.gravado()).isFalse();
        verify(osRepo, never()).save(any());
        verify(diarioRepo, never()).save(any());
        verify(veiculoService, never()).criar(any());
    }

    @Test
    void ordensDeServico() throws Exception {
        ResumoDestino os = destino(service.analisar("gestao.xlsx", gestaoDeFrotas(), null, null, "veiculos"), "ordens-servico");

        assertThat(os.novos()).isEqualTo(3); // 201 (F-04 = frota 4), 203 (F-23) e 204 (F-88, criada no mesmo envio)
        assertThat(os.complementados()).isEqualTo(1); // 55: estava aberta, a planilha diz Finalizado
        assertThat(os.erros()).extracting(e -> e.linha() + " " + e.mensagem()).anySatisfy(m -> assertThat(m)
                        .startsWith("4 ").contains("\"Almoxarifado\" não está cadastrada"))
                .anySatisfy(m -> assertThat(m).startsWith("6 ").contains("OS nº 203 repetida no arquivo"))
                .anySatisfy(m -> assertThat(m).startsWith("8 ").contains("OS nº 96 já existe no sistema com outro serviço"))
                // a frota 88 só existe porque a aba de veículos a cria no mesmo envio
                .noneSatisfy(m -> assertThat(m).startsWith("9 "));
        assertThat(os.avisos()).anyMatch(x -> x.startsWith("1 OS concluída(s)/cancelada(s) sem data de conclusão"));
    }

    @Test
    void diarioPulaOQueJaFoiLancadoEMesesConsolidados() throws Exception {
        ResumoDestino d = destino(service.analisar("gestao.xlsx", gestaoDeFrotas(), null, null, "veiculos"), "diario-bordo");

        assertThat(d.linhas()).isEqualTo(9); // a linha só com células vazias formatadas não conta
        // novos: 03/02 do caminhão, 05/04, 10/04 e 11/04 da escavadeira e 12/04 da frota 88 (criada no mesmo envio)
        assertThat(d.novos()).isEqualTo(5);
        assertThat(d.ignoradas()).isEqualTo(2); // 02/02 já lançado; março/2026 da escavadeira tem o consolidado
        assertThat(d.consolidados()).isEqualTo(1); // 03/02 repetido no arquivo
        assertThat(d.erros()).singleElement().satisfies(e -> {
            assertThat(e.linha()).isEqualTo(6);
            assertThat(e.mensagem()).contains("final (4050) menor que o inicial (40400)");
        });
    }

    @Test
    void importaNaOrdemEUsaOVeiculoCriadoNoMesmoEnvio() throws Exception {
        AnaliseMultipla r = service.importar("gestao.xlsx", gestaoDeFrotas(), null, null, "veiculos");
        assertThat(r.gravado()).isTrue();

        var criado = ArgumentCaptor.forClass(FrotaDTO.VeiculoRequest.class);
        verify(veiculoService).criar(criado.capture());
        assertThat(criado.getValue().frotaNumero()).isEqualTo("88");
        assertThat(criado.getValue().anoFabricacao()).isEqualTo(2019); // "2019/20"

        var os = ArgumentCaptor.forClass(OrdemServico.class);
        verify(osRepo, times(3)).save(os.capture());
        OrdemServico bateria = os.getAllValues().get(0);
        assertThat(bateria.getNumero()).isEqualTo(201);
        assertThat(bateria.getVeiculo()).isSameAs(caminhao);
        assertThat(bateria.getStatus()).isEqualTo(OrdemServico.Status.CONCLUIDA);
        assertThat(bateria.getDataConclusao()).isEqualTo(LocalDate.of(2026, 6, 17));
        assertThat(os.getAllValues().get(1).getPrioridade()).isEqualTo(2);
        // OS 55 encerrada com a data da planilha
        OrdemServico afericao = osRepo.findById(9L).orElseThrow();
        assertThat(afericao.getStatus()).isEqualTo(OrdemServico.Status.CONCLUIDA);
        assertThat(afericao.getDataConclusao()).isEqualTo(LocalDate.of(2026, 1, 10));
        assertThat(afericao.getPrioridade()).isEqualTo(3);

        var diarios = ArgumentCaptor.forClass(DiarioBordo.class);
        verify(diarioRepo, times(5)).save(diarios.capture());
        DiarioBordo strada = diarios.getAllValues().get(4);
        assertThat(strada.getVeiculo().getFrotaNumero()).isEqualTo("88");
        assertThat(strada.getMotoristaNome()).isEqualTo("Ana");
        assertThat(diarios.getAllValues().get(0).getValorCombustivel()).isEqualByComparingTo("320.50");
        // revisão mais nova substitui a do cadastro; o km atual só sobe
        assertThat(caminhao.getDataUltimaRevisao()).isEqualTo(LocalDate.of(2026, 11, 10));
        assertThat(caminhao.getMedidorUltimaRevisao()).isEqualTo(40_500d);
        assertThat(caminhao.getMedidorAtual()).isEqualTo(40_517d);
        // a escavadeira não tinha revisão: passa a ter. O horímetro atual é o do lançamento mais recente (11/04), não o
        // maior (84.258 em 05/04); o da aba de revisões (8.500) é menor e não desce o atual
        assertThat(escavadeira.getDataUltimaRevisao()).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(escavadeira.getMedidorAtual()).isEqualTo(9_016.5d);

        // entregas: jan/26 "Não entregue" → "Entregue"; fev/26 já estava; a 88 ganha jan/26; mês futuro ignorado
        var marcas = ArgumentCaptor.forClass(DiarioEntrega.class);
        verify(entregaRepo, times(2)).save(marcas.capture());
        assertThat(marcas.getAllValues()).extracting(m -> m.getVeiculo().getFrotaNumero() + " " + m.getMes() + " " + m.getEntregue())
                .containsExactly("4 2026-01 true", "88 2026-01 false");
    }

    @Test
    void duasAbasDeOsComAMesmaNumeracaoGeramAviso() throws Exception {
        Object[] cab = l("ID OS", "Data Abertura", "Solicitante", "Descrição do Serviço", "Frota", "Status");
        byte[] arquivo = xlsxAbas(
                "Controle de O.S", linhas(cab, l(301d, LocalDate.of(2026, 5, 2), "Ana", "Trocar pneu", "F-4", "Pendente")),
                "Controle De OS", linhas(cab, l(301d, LocalDate.of(2026, 5, 9), "Rui", "Lavar caçamba", "F-23", "Pendente"),
                        l(302d, LocalDate.of(2026, 5, 9), "Rui", "Lubrificar", "F-23", "Pendente")));
        ResumoDestino os = destino(service.analisar("os.xlsx", arquivo, null, null, "veiculos"), "ordens-servico");
        assertThat(os.avisos().get(0)).contains("\"Controle de O.S\" e \"Controle De OS\"").contains("(1 caso(s))")
                .contains("marque a outra como Ignorar");

        // ignorando a segunda aba, o aviso some
        os = destino(service.analisar("os.xlsx", arquivo, null, Map.of("Controle De OS", List.of()), "veiculos"), "ordens-servico");
        assertThat(os.avisos()).noneMatch(x -> x.contains("mesmos números"));
        assertThat(os.novos()).isEqualTo(1);
    }

    @Test
    void chaveDaFrotaAceitaPrefixoEZerosAEsquerda() {
        assertThat(ImportacaoFrotaService.chaveFrota("F-04")).isEqualTo("4");
        assertThat(ImportacaoFrotaService.chaveFrota("F-9")).isEqualTo("9");
        assertThat(ImportacaoFrotaService.chaveFrota("Frota 10")).isEqualTo("10");
        assertThat(ImportacaoFrotaService.chaveFrota("0")).isEqualTo("0");
        assertThat(ImportacaoFrotaService.chaveFrota("Equipe - Thiago")).isEqualTo("equipethiago");
        assertThat(ImportacaoFrotaService.prioridade("Prioridade 1")).isEqualTo(1);
        assertThat(ImportacaoFrotaService.prioridade("")).isNull();
        assertThat(ImportacaoFrotaService.entregue("Não entregue")).isFalse();
        assertThat(ImportacaoFrotaService.entregue("Entregue")).isTrue();
    }
}
