package br.com.transjobes.epi.service.biometria;

import br.com.transjobes.epi.dto.BiometriaDTO;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.biometria.DescritorFacialConverter;
import br.com.transjobes.epi.model.biometria.FuncionarioBiometria;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.repository.biometria.FuncionarioBiometriaRepository;
import br.com.transjobes.epi.security.UsuarioLogado;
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

import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiometriaServiceTest {

    @Mock FuncionarioBiometriaRepository repo;
    @Mock FuncionarioRepository funcionarioRepo;
    @Mock PasswordEncoder encoder;
    @Mock UsuarioLogado usuarioLogado;
    @Mock AuditoriaBiometricaService auditoria;
    @InjectMocks BiometriaService service;

    Funcionario joao;

    @BeforeEach
    void setUp() {
        joao = new Funcionario();
        joao.setId(10L);
        joao.setMatricula("10");
        joao.setAtivo(true);
        when(funcionarioRepo.findById(10L)).thenReturn(Optional.of(joao));
        when(encoder.encode(any())).thenReturn("bcrypt");
    }

    /** Vetor unitário aleatório (como os descritores do face-api) e variações com ruído. */
    static float[] rosto(long semente) {
        Random r = new Random(semente);
        float[] v = new float[128];
        for (int i = 0; i < 128; i++) v[i] = (float) r.nextGaussian();
        return BiometriaService.normalizar(v);
    }

    static float[] ruido(float[] base, double intensidade, long semente) {
        Random r = new Random(semente);
        float[] v = base.clone();
        for (int i = 0; i < v.length; i++) v[i] += (float) (r.nextGaussian() * intensidade);
        return v;
    }

    private FuncionarioBiometria cadastrado(float[] template) {
        FuncionarioBiometria b = new FuncionarioBiometria();
        b.setFuncionario(joao);
        b.setDescritor(template);
        when(repo.findByFuncionarioId(10L)).thenReturn(Optional.of(b));
        return b;
    }

    @Test
    void mesmaPessoaComVariacaoNaturalEhAprovada() {
        float[] joaoRosto = rosto(1);
        cadastrado(joaoRosto);
        var v = service.verificar(10L, List.of(ruido(joaoRosto, 0.01, 2), ruido(joaoRosto, 0.01, 3)));
        assertThat(v.aprovado()).isTrue();
        assertThat(v.score()).isGreaterThan(0.6);
    }

    @Test
    void outraPessoaEhRecusada() {
        cadastrado(rosto(1));
        var v = service.verificar(10L, List.of(rosto(99), ruido(rosto(99), 0.01, 4)));
        assertThat(v.aprovado()).isFalse();
        assertThat(v.motivo()).isEqualTo("Rosto não reconhecido");
    }

    @Test
    void amostrasIdenticasSaoTratadasComoReenvio() {
        float[] joaoRosto = rosto(1);
        cadastrado(joaoRosto);
        var v = service.verificar(10L, List.of(joaoRosto, joaoRosto.clone()));
        assertThat(v.aprovado()).isFalse();
    }

    @Test
    void descritorComTamanhoErradoEhRejeitado() {
        cadastrado(rosto(1));
        assertThatThrownBy(() -> service.verificar(10L, List.of(new float[64])))
                .isInstanceOf(RegraNegocioException.class);
    }

    @Test
    void cadastroGuardaMediaNormalizadaEExigePin() {
        float[] base = rosto(5);
        var amostras = List.of(ruido(base, 0.01, 1), ruido(base, 0.01, 2), ruido(base, 0.01, 3));
        when(repo.findByFuncionarioId(10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.cadastrar(10L, new BiometriaDTO.CadastroRequest(amostras, 0.9, true, "v1", ""), null))
                .hasMessageContaining("PIN");

        service.cadastrar(10L, new BiometriaDTO.CadastroRequest(amostras, 0.9, true, "v1", "1234"), "ip");
        ArgumentCaptor<FuncionarioBiometria> cap = ArgumentCaptor.forClass(FuncionarioBiometria.class);
        verify(repo).save(cap.capture());
        assertThat(BiometriaService.distancia(cap.getValue().getDescritor(), base)).isLessThan(0.1);
        assertThat(cap.getValue().getPinHash()).isEqualTo("bcrypt");
        assertThat(cap.getValue().getConsentimentoVersao()).isEqualTo("v1");
    }

    @Test
    void cadastroRecusaRostoJaCadastradoEmOutroFuncionario() {
        float[] base = rosto(5);
        Funcionario maria = new Funcionario();
        maria.setId(11L);
        maria.setMatricula("11");
        FuncionarioBiometria daMaria = new FuncionarioBiometria();
        daMaria.setFuncionario(maria);
        daMaria.setDescritor(base);
        when(repo.findAll()).thenReturn(List.of(daMaria));
        when(repo.findByFuncionarioId(10L)).thenReturn(Optional.empty());

        var amostras = List.of(ruido(base, 0.01, 1), ruido(base, 0.01, 2), ruido(base, 0.01, 3));
        assertThatThrownBy(() -> service.cadastrar(10L, new BiometriaDTO.CadastroRequest(amostras, 0.9, true, "v1", "1234"), null))
                .hasMessageContaining("matrícula 11");
    }

    @Test
    void cadastroRecusaAmostrasDePessoasDiferentes() {
        when(repo.findByFuncionarioId(10L)).thenReturn(Optional.empty());
        var amostras = List.of(rosto(1), rosto(2), rosto(3));
        assertThatThrownBy(() -> service.cadastrar(10L, new BiometriaDTO.CadastroRequest(amostras, 0.9, true, "v1", "1234"), null))
                .hasMessageContaining("consistentes");
    }

    @Test
    void cadastroRecusaCapturaDeBaixaQualidade() {
        assertThatThrownBy(() -> service.cadastrar(10L,
                new BiometriaDTO.CadastroRequest(List.of(rosto(1), rosto(1), rosto(1)), 0.4, true, "v1", "1234"), null))
                .hasMessageContaining("Qualidade");
    }

    // ------------------------------------------------------------------ criptografia em repouso
    @Test
    void conversorCifraComIvAleatorioEDecifraIgual() {
        var conv = new DescritorFacialConverter(Base64.getEncoder().encodeToString(new byte[32]));
        float[] v = rosto(7);
        String c1 = conv.convertToDatabaseColumn(v);
        String c2 = conv.convertToDatabaseColumn(v);
        assertThat(c1).isNotEqualTo(c2);                 // IV aleatório
        assertThat(c1).doesNotContain(String.valueOf(v[0]));
        assertThat(conv.convertToEntityAttribute(c1)).containsExactly(v);
    }

    @Test
    void conversorDetectaAdulteracao() {
        var conv = new DescritorFacialConverter(Base64.getEncoder().encodeToString(new byte[32]));
        byte[] bytes = Base64.getDecoder().decode(conv.convertToDatabaseColumn(rosto(7)));
        bytes[20] ^= 1;
        String adulterado = Base64.getEncoder().encodeToString(bytes);
        assertThatThrownBy(() -> conv.convertToEntityAttribute(adulterado)).isInstanceOf(IllegalStateException.class);
    }
}
