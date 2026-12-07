package br.com.transjobes.epi.service.requisicao;

import br.com.transjobes.epi.dto.RequisicaoDTO.*;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.Movimentacao;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.model.Usuario;
import br.com.transjobes.epi.model.frota.OrdemServico;
import br.com.transjobes.epi.model.frota.Veiculo;
import br.com.transjobes.epi.model.requisicao.MetodoValidacao;
import br.com.transjobes.epi.model.requisicao.RequisicaoMaterial;
import br.com.transjobes.epi.model.requisicao.RequisicaoMaterial.Status;
import br.com.transjobes.epi.repository.EpiRepository;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.repository.MovimentacaoRepository;
import br.com.transjobes.epi.repository.UsuarioRepository;
import br.com.transjobes.epi.repository.biometria.BiometriaLogRepository;
import br.com.transjobes.epi.repository.requisicao.RequisicaoMaterialRepository;
import br.com.transjobes.epi.security.UsuarioLogado;
import br.com.transjobes.epi.service.biometria.AuditoriaBiometricaService;
import br.com.transjobes.epi.service.biometria.BiometriaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisicaoServiceTest {

    @Mock RequisicaoMaterialRepository repo;
    @Mock EpiRepository epiRepo;
    @Mock FuncionarioRepository funcionarioRepo;
    @Mock MovimentacaoRepository movRepo;
    @Mock UsuarioRepository usuarioRepo;
    @Mock BiometriaLogRepository logRepo;
    @Mock BiometriaService biometria;
    @Mock AuditoriaBiometricaService auditoria;
    @Mock UsuarioLogado usuarioLogado;
    @Mock PasswordEncoder encoder;
    @InjectMocks RequisicaoService service;

    Epi filtro;
    Funcionario joao;
    Funcionario maria;
    OrdemServico os;
    Usuario almoxarife;

    static final float[] ROSTO = new float[128];

    @BeforeEach
    void setUp() {
        filtro = new Epi();
        filtro.setId(1L);
        filtro.setDescricao("Filtro de óleo");
        filtro.setValorUnitario(new BigDecimal("80.00"));
        filtro.setSaldoAtual(5);
        when(epiRepo.travar(1L)).thenReturn(Optional.of(filtro));

        joao = funcionario(10L, "João");
        maria = funcionario(11L, "Maria");
        when(funcionarioRepo.findById(10L)).thenReturn(Optional.of(joao));
        when(funcionarioRepo.findById(11L)).thenReturn(Optional.of(maria));

        Veiculo v = new Veiculo();
        v.setFrotaNumero("23");
        v.setEquipamento("Escavadeira");
        os = new OrdemServico();
        os.setId(100L);
        os.setNumero(321);
        os.setDescricao("Troca de óleo");
        os.setVeiculo(v);
        os.setDataAbertura(LocalDate.now());
        os.setCustoPecas(new BigDecimal("50.00"));

        almoxarife = new Usuario();
        almoxarife.setId(2L);
        almoxarife.setNome("Almoxarife");
        when(usuarioLogado.atual()).thenReturn(almoxarife);
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(movRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(biometria.getScoreDeteccaoMinimo()).thenReturn(0.6);
    }

    private static Funcionario funcionario(Long id, String nome) {
        Funcionario f = new Funcionario();
        f.setId(id);
        f.setNome(nome);
        f.setMatricula(String.valueOf(id));
        f.setAtivo(true);
        return f;
    }

    private RequisicaoMaterial requisicaoPendente(Funcionario autorizado, int qtd) {
        RequisicaoMaterial r = service.criar(os, new NovaRequest(List.of(new ItemRequest(1L, qtd)),
                autorizado != null ? autorizado.getId() : null, null));
        r.setId(7L);
        when(repo.findById(7L)).thenReturn(Optional.of(r));
        return r;
    }

    private RetiradaFacialRequest facial(Long funcionarioId) {
        return new RetiradaFacialRequest(funcionarioId, List.of(ROSTO, ROSTO), 0.92, true);
    }

    // ------------------------------------------------------------------ reserva
    @Test
    void criarReservaSaldoSemBaixarEstoque() {
        RequisicaoMaterial r = requisicaoPendente(joao, 3);

        assertThat(r.getStatus()).isEqualTo(Status.AGUARDANDO_RETIRADA);
        assertThat(filtro.getSaldoAtual()).isEqualTo(5);
        assertThat(filtro.getSaldoReservado()).isEqualTo(3);
        assertThat(filtro.getSaldoDisponivel()).isEqualTo(2);
    }

    @Test
    void naoReservaAlemDoDisponivel() {
        requisicaoPendente(joao, 4);
        assertThatThrownBy(() -> service.criar(os, new NovaRequest(List.of(new ItemRequest(1L, 2)), null, null)))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessageContaining("disponível 1");
    }

    @Test
    void linhasRepetidasDoMesmoItemSaoSomadas() {
        RequisicaoMaterial r = service.criar(os, new NovaRequest(
                List.of(new ItemRequest(1L, 1), new ItemRequest(1L, 2)), null, null));
        assertThat(r.getItens()).hasSize(1);
        assertThat(r.getItens().get(0).getQuantidade()).isEqualTo(3);
    }

    @Test
    void cancelarLiberaReserva() {
        requisicaoPendente(joao, 3);
        var resp = service.cancelar(7L);
        assertThat(resp.status()).isEqualTo(Status.CANCELADA);
        assertThat(filtro.getSaldoReservado()).isZero();
    }

    @Test
    void naoRequisitaParaOsEncerrada() {
        os.setStatus(OrdemServico.Status.CONCLUIDA);
        assertThatThrownBy(() -> service.criar(os, new NovaRequest(List.of(new ItemRequest(1L, 1)), null, null)))
                .isInstanceOf(RegraNegocioException.class);
    }

    // ------------------------------------------------------------------ retirada facial
    @Test
    void retiradaFacialAprovadaBaixaEstoqueGeraSaidaEAtualizaOs() {
        RequisicaoMaterial r = requisicaoPendente(joao, 2);
        when(biometria.verificar(eq(10L), anyList()))
                .thenReturn(new BiometriaService.Verificacao(true, 0.18, 0.82, null));

        var res = service.retirarFacial(7L, facial(10L), "10.0.0.1");

        assertThat(res.aprovado()).isTrue();
        assertThat(filtro.getSaldoAtual()).isEqualTo(3);
        assertThat(filtro.getSaldoReservado()).isZero();
        assertThat(os.getCustoPecas()).isEqualByComparingTo("210.00"); // 50 + 2 × 80
        assertThat(os.getStatus()).isEqualTo(OrdemServico.Status.EM_ANDAMENTO);
        assertThat(r.getStatus()).isEqualTo(Status.RETIRADO);
        assertThat(r.getRetiradoPor()).isSameAs(joao);
        assertThat(r.getMetodoValidacao()).isEqualTo(MetodoValidacao.FACIAL);
        assertThat(r.getScoreBiometrico()).isEqualByComparingTo("0.82");

        ArgumentCaptor<Movimentacao> mov = ArgumentCaptor.forClass(Movimentacao.class);
        verify(movRepo).save(mov.capture());
        assertThat(mov.getValue().getTipo()).isEqualTo(TipoMovimentacao.ENTREGA);
        assertThat(mov.getValue().getOrdemServico()).isSameAs(os);
        assertThat(mov.getValue().getFuncionario()).isSameAs(joao);
        assertThat(mov.getValue().getScoreBiometrico()).isEqualByComparingTo("0.82");
        assertThat(mov.getValue().getValorTotal()).isEqualByComparingTo("160.00");
    }

    @Test
    void rostoNaoReconhecidoNaoAlteraNadaERegistraFalha() {
        RequisicaoMaterial r = requisicaoPendente(joao, 2);
        when(biometria.verificar(eq(10L), anyList()))
                .thenReturn(new BiometriaService.Verificacao(false, 0.71, 0.29, "Rosto não reconhecido"));

        var res = service.retirarFacial(7L, facial(10L), "10.0.0.1");

        assertThat(res.aprovado()).isFalse();
        assertThat(res.mensagem()).isEqualTo("Rosto não reconhecido");
        assertThat(res.tentativasRestantes()).isEqualTo(4);
        assertThat(r.getStatus()).isEqualTo(Status.AGUARDANDO_RETIRADA);
        assertThat(filtro.getSaldoAtual()).isEqualTo(5);
        assertThat(filtro.getSaldoReservado()).isEqualTo(2);
        verify(movRepo, never()).save(any());
        verify(auditoria).registrar(argThat(l -> !l.sucesso() && l.requisicaoId().equals(7L)));
    }

    @Test
    void semProvaDeVidaNemComparaORosto() {
        requisicaoPendente(joao, 1);
        var res = service.retirarFacial(7L, new RetiradaFacialRequest(10L, List.of(ROSTO, ROSTO), 0.9, false), null);
        assertThat(res.aprovado()).isFalse();
        verify(biometria, never()).verificar(any(), any());
    }

    @Test
    void outroColaboradorNaoPodeRetirarRequisicaoNominal() {
        requisicaoPendente(joao, 1);
        assertThatThrownBy(() -> service.retirarFacial(7L, facial(11L), null))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessageContaining("só pode ser retirada por João");
    }

    @Test
    void requisicaoSemAutorizadoAceitaQualquerColaboradorAtivo() {
        requisicaoPendente(null, 1);
        when(biometria.verificar(eq(11L), anyList()))
                .thenReturn(new BiometriaService.Verificacao(true, 0.2, 0.8, null));
        assertThat(service.retirarFacial(7L, facial(11L), null).aprovado()).isTrue();
    }

    @Test
    void bloqueiaFacialAposLimiteDeTentativas() {
        requisicaoPendente(joao, 1);
        when(logRepo.countByRequisicaoIdAndEventoAndSucessoFalseAndDataHoraAfter(eq(7L), any(), any())).thenReturn(5L);
        assertThatThrownBy(() -> service.retirarFacial(7L, facial(10L), null))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessageContaining("contingência");
    }

    @Test
    void naoRetiraDuasVezes() {
        requisicaoPendente(joao, 1);
        when(biometria.verificar(eq(10L), anyList()))
                .thenReturn(new BiometriaService.Verificacao(true, 0.2, 0.8, null));
        service.retirarFacial(7L, facial(10L), null);
        assertThatThrownBy(() -> service.retirarFacial(7L, facial(10L), null))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessageContaining("já foi retirada");
    }

    // ------------------------------------------------------------------ contingência
    private Usuario supervisor() {
        Usuario s = new Usuario();
        s.setId(1L);
        s.setNome("Supervisor");
        s.setPerfil(Usuario.Perfil.ADMIN);
        s.setSenhaHash("hash");
        when(usuarioRepo.findByEmailIgnoreCase("sup@transjobes.com.br")).thenReturn(Optional.of(s));
        return s;
    }

    private RetiradaContingenciaRequest contingencia(String pin, String senha) {
        return new RetiradaContingenciaRequest(10L, pin, "sup@transjobes.com.br", senha, "Câmera do almoxarifado com defeito");
    }

    @Test
    void contingenciaComPinESupervisorValidosEfetivaComAuditoria() {
        RequisicaoMaterial r = requisicaoPendente(joao, 1);
        Usuario sup = supervisor();
        when(biometria.possuiPin(10L)).thenReturn(true);
        when(biometria.pinConfere(10L, "1234")).thenReturn(true);
        when(encoder.matches("senha-sup", "hash")).thenReturn(true);

        var res = service.retirarContingencia(7L, contingencia("1234", "senha-sup"), "10.0.0.2");

        assertThat(res.aprovado()).isTrue();
        assertThat(r.getMetodoValidacao()).isEqualTo(MetodoValidacao.CONTINGENCIA);
        assertThat(r.getAutorizadoPor()).isSameAs(sup);
        assertThat(r.getJustificativa()).contains("Câmera");
        assertThat(filtro.getSaldoAtual()).isEqualTo(4);
        verify(auditoria).registrar(argThat(l -> l.sucesso() && l.supervisorId().equals(1L)));
    }

    @Test
    void contingenciaComPinErradoFalhaERegistra() {
        RequisicaoMaterial r = requisicaoPendente(joao, 1);
        supervisor();
        when(biometria.possuiPin(10L)).thenReturn(true);
        when(biometria.pinConfere(10L, "0000")).thenReturn(false);

        assertThatThrownBy(() -> service.retirarContingencia(7L, contingencia("0000", "x"), null))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("PIN");
        assertThat(r.getStatus()).isEqualTo(Status.AGUARDANDO_RETIRADA);
        verify(auditoria).registrar(argThat(l -> !l.sucesso()));
    }

    @Test
    void contingenciaExigeSupervisorAdministrador() {
        requisicaoPendente(joao, 1);
        Usuario sup = supervisor();
        sup.setPerfil(Usuario.Perfil.ALMOXARIFE);
        when(biometria.possuiPin(10L)).thenReturn(true);
        when(biometria.pinConfere(10L, "1234")).thenReturn(true);
        when(encoder.matches(any(), any())).thenReturn(true);

        assertThatThrownBy(() -> service.retirarContingencia(7L, contingencia("1234", "senha"), null))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("supervisor");
    }

    // ------------------------------------------------------------------ perfis, aprovação e edição
    private Epi luva() {
        Epi l = new Epi();
        l.setId(2L);
        l.setDescricao("Luva nitrílica");
        l.setValorUnitario(new BigDecimal("10.00"));
        l.setSaldoAtual(10);
        when(epiRepo.travar(2L)).thenReturn(Optional.of(l));
        return l;
    }

    private RequisicaoMaterial comoSolicitante(int qtd) {
        Usuario operador = new Usuario();
        operador.setId(9L);
        operador.setNome("Operador");
        operador.setPerfil(Usuario.Perfil.SOLICITANTE);
        when(usuarioLogado.atual()).thenReturn(operador);
        RequisicaoMaterial r = service.criar(os, new NovaRequest(List.of(new ItemRequest(1L, qtd)), null, null));
        r.setId(8L);
        when(repo.findById(8L)).thenReturn(Optional.of(r));
        when(usuarioLogado.atual()).thenReturn(almoxarife);
        return r;
    }

    @Test
    void solicitanteRegistraPedidoSemReservarEstoque() {
        RequisicaoMaterial r = comoSolicitante(3);
        assertThat(r.getStatus()).isEqualTo(Status.SOLICITADA);
        assertThat(filtro.getSaldoReservado()).isZero();
    }

    @Test
    void solicitacaoNaoPodeSerRetiradaAntesDaAprovacao() {
        comoSolicitante(1);
        assertThatThrownBy(() -> service.retirarFacial(8L, facial(10L), null))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("aprovação");
    }

    @Test
    void aprovarSolicitacaoReservaEstoqueERegistraAnalista() {
        comoSolicitante(3);
        var resp = service.aprovar(8L);
        assertThat(resp.status()).isEqualTo(Status.AGUARDANDO_RETIRADA);
        assertThat(resp.analisadoPor()).isEqualTo("Almoxarife");
        assertThat(filtro.getSaldoReservado()).isEqualTo(3);
    }

    @Test
    void aprovacaoFalhaSemSaldoENaoReservaNada() {
        comoSolicitante(6);
        assertThatThrownBy(() -> service.aprovar(8L)).isInstanceOf(RegraNegocioException.class);
        assertThat(filtro.getSaldoReservado()).isZero();
    }

    @Test
    void rejeitarExigeMotivo() {
        comoSolicitante(1);
        assertThatThrownBy(() -> service.rejeitar(8L, " ")).isInstanceOf(RegraNegocioException.class);
        var resp = service.rejeitar(8L, "Peça será comprada fora");
        assertThat(resp.status()).isEqualTo(Status.REJEITADA);
        assertThat(resp.motivoCancelamento()).isEqualTo("Peça será comprada fora");
    }

    @Test
    void editarQuantidadeAjustaReservaPelaDiferenca() {
        requisicaoPendente(joao, 2);
        service.atualizar(7L, new NovaRequest(List.of(new ItemRequest(1L, 4)), null, null));
        assertThat(filtro.getSaldoReservado()).isEqualTo(4);
        service.atualizar(7L, new NovaRequest(List.of(new ItemRequest(1L, 1)), null, null));
        assertThat(filtro.getSaldoReservado()).isEqualTo(1);
    }

    @Test
    void substituirItemLiberaOAntigoEReservaONovo() {
        Epi luva = luva();
        RequisicaoMaterial r = requisicaoPendente(joao, 2);
        var resp = service.atualizar(7L, new NovaRequest(List.of(new ItemRequest(2L, 5)), null, "trocar por luva"));
        assertThat(filtro.getSaldoReservado()).isZero();
        assertThat(luva.getSaldoReservado()).isEqualTo(5);
        assertThat(r.getItens()).hasSize(1);
        assertThat(resp.itens().get(0).epiId()).isEqualTo(2L);
        assertThat(resp.funcionarioAutorizadoId()).isNull();
        assertThat(resp.atualizadoPor()).isEqualTo("Almoxarife");
    }

    @Test
    void edicaoAlemDoDisponivelNaoAlteraNada() {
        Epi luva = luva();
        requisicaoPendente(joao, 2);
        assertThatThrownBy(() -> service.atualizar(7L, new NovaRequest(
                List.of(new ItemRequest(2L, 1), new ItemRequest(1L, 9)), null, null)))
                .isInstanceOf(RegraNegocioException.class);
        assertThat(filtro.getSaldoReservado()).isEqualTo(2);
        assertThat(luva.getSaldoReservado()).isZero();
    }

    @Test
    void editarSolicitacaoNaoMexeNoEstoque() {
        RequisicaoMaterial r = comoSolicitante(1);
        service.atualizar(8L, new NovaRequest(List.of(new ItemRequest(1L, 3)), null, null));
        assertThat(r.getItens().get(0).getQuantidade()).isEqualTo(3);
        assertThat(filtro.getSaldoReservado()).isZero();
    }

    @Test
    void naoEditaRequisicaoJaRetirada() {
        RequisicaoMaterial r = requisicaoPendente(joao, 1);
        r.setStatus(Status.RETIRADO);
        assertThatThrownBy(() -> service.atualizar(7L, new NovaRequest(List.of(new ItemRequest(1L, 2)), null, null)))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("já foi retirada");
    }

    @Test
    void cancelarSolicitacaoNaoLiberaReservaInexistente() {
        requisicaoPendente(joao, 2);
        comoSolicitante(1);
        service.cancelar(8L, "desistiu");
        assertThat(filtro.getSaldoReservado()).isEqualTo(2);
    }

    @Test
    void custoDePecasSomaExternoEBaixadoDoAlmoxarifado() {
        os.setCustoPecasExterno(new BigDecimal("30.00"));
        os.recalcularCustoPecas(new BigDecimal("160.00"));
        assertThat(os.getCustoPecas()).isEqualByComparingTo("190.00");
        assertThat(os.getCustoPecasAlmoxarifado()).isEqualByComparingTo("160.00");
    }
}
