package br.com.transjobes.epi.service.biometria;

import br.com.transjobes.epi.dto.BiometriaDTO;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.biometria.BiometriaLog.Evento;
import br.com.transjobes.epi.model.biometria.FuncionarioBiometria;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.repository.biometria.FuncionarioBiometriaRepository;
import br.com.transjobes.epi.security.UsuarioLogado;
import br.com.transjobes.epi.service.biometria.AuditoriaBiometricaService.Registro;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Biometria facial (verificação 1:1).
 * <p>
 * O navegador extrai, com face-api (ResNet-34), um descritor de 128 dimensões por quadro. Aqui:
 * <ul>
 *   <li><b>cadastro</b>: confere a consistência das amostras, impede o mesmo rosto em dois cadastros
 *       (busca 1:N) e grava a média normalizada, cifrada;</li>
 *   <li><b>verificação</b>: distância euclidiana média entre as amostras ao vivo e o template.
 *       Distância ≤ {@code app.biometria.distancia-maxima} = mesma pessoa.
 *       O "score" exibido é {@code 1 - distância}.</li>
 * </ul>
 * A comparação é feita no servidor: o navegador nunca recebe o template e não decide a aprovação.
 */
@Service
@RequiredArgsConstructor
public class BiometriaService {

    public static final int DIMENSOES = 128;
    public static final String MODELO = "face-api/resnet34-128";

    private final FuncionarioBiometriaRepository repo;
    private final FuncionarioRepository funcionarioRepo;
    private final PasswordEncoder encoder;
    private final UsuarioLogado usuarioLogado;
    private final AuditoriaBiometricaService auditoria;

    /** Limite de distância para considerar a mesma pessoa (face-api recomenda 0.6; usamos mais rígido). */
    @Value("${app.biometria.distancia-maxima:0.5}")
    double distanciaMaxima = 0.5;

    /** Confiança mínima de detecção do rosto exigida em cada amostra. */
    @Value("${app.biometria.score-deteccao-minimo:0.6}")
    double scoreDeteccaoMinimo = 0.6;

    /** Resultado da comparação 1:1. */
    public record Verificacao(boolean aprovado, double distancia, double score, String motivo) {}

    // ------------------------------------------------------------------ consulta
    @Transactional(readOnly = true)
    public BiometriaDTO.StatusResponse status(Long funcionarioId) {
        obterFuncionario(funcionarioId);
        return repo.findByFuncionarioId(funcionarioId)
                .map(b -> new BiometriaDTO.StatusResponse(true, b.getPinHash() != null, b.getAmostras(), b.getModelo(),
                        b.getConsentimentoEm(), b.getConsentimentoVersao(),
                        b.getAtualizadoEm() != null ? b.getAtualizadoEm() : b.getCriadoEm()))
                .orElse(BiometriaDTO.StatusResponse.vazio());
    }

    /** funcionarioId → data da biometria, para a listagem de funcionários (sem ler descritores). */
    @Transactional(readOnly = true)
    public Map<Long, LocalDateTime> resumo() {
        return repo.listarResumo().stream()
                .collect(Collectors.toMap(FuncionarioBiometriaRepository.Resumo::getFuncionarioId,
                        FuncionarioBiometriaRepository.Resumo::getAtualizadoEm));
    }

    @Transactional(readOnly = true)
    public boolean possui(Long funcionarioId) {
        return repo.existsByFuncionarioId(funcionarioId);
    }

    // ------------------------------------------------------------------ cadastro
    @Transactional
    public BiometriaDTO.StatusResponse cadastrar(Long funcionarioId, BiometriaDTO.CadastroRequest req, String ip) {
        Funcionario f = obterFuncionario(funcionarioId);
        if (!f.getAtivo()) throw new RegraNegocioException("Funcionário inativo não pode ter biometria cadastrada");
        if (req.scoreDeteccao() < scoreDeteccaoMinimo)
            throw new RegraNegocioException(String.format(
                    "Qualidade da captura insuficiente (%.2f). Melhore a iluminação e centralize o rosto.", req.scoreDeteccao()));

        List<float[]> amostras = validarAmostras(req.amostras());
        // todas as amostras precisam ser do mesmo rosto (evita trocar de pessoa no meio da captura)
        for (int i = 0; i < amostras.size(); i++)
            for (int j = i + 1; j < amostras.size(); j++)
                if (distancia(amostras.get(i), amostras.get(j)) > distanciaMaxima)
                    throw new RegraNegocioException("As capturas não são consistentes. Mantenha apenas um rosto na câmera e tente de novo.");

        float[] template = normalizar(media(amostras));

        // 1:N – o mesmo rosto não pode estar cadastrado para outro funcionário
        for (FuncionarioBiometria outro : repo.findAll()) {
            if (outro.getFuncionario().getId().equals(funcionarioId)) continue;
            if (distancia(template, outro.getDescritor()) <= distanciaMaxima)
                throw new RegraNegocioException("Este rosto já está cadastrado para outro funcionário (matrícula "
                        + outro.getFuncionario().getMatricula() + ").");
        }

        FuncionarioBiometria b = repo.findByFuncionarioId(funcionarioId).orElseGet(FuncionarioBiometria::new);
        boolean novo = b.getId() == null;
        if (novo && (req.pin() == null || req.pin().isBlank()))
            throw new RegraNegocioException("Defina um PIN de 4 a 6 dígitos para a retirada em contingência");

        b.setFuncionario(f);
        b.setDescritor(template);
        b.setModelo(MODELO);
        b.setAmostras(amostras.size());
        if (req.pin() != null && !req.pin().isBlank()) b.setPinHash(encoder.encode(req.pin()));
        b.setConsentimentoEm(LocalDateTime.now());
        b.setConsentimentoVersao(req.versaoTermo());
        var operador = usuarioLogado.atual();
        b.setRegistradoPor(operador);
        repo.save(b);

        auditoria.registrar(new Registro(Evento.CADASTRO, true, funcionarioId, null,
                operador != null ? operador.getId() : null, null, req.scoreDeteccao(), null,
                (novo ? "Cadastro" : "Atualização") + " · termo " + req.versaoTermo(), ip));
        return status(funcionarioId);
    }

    /** Revogação do consentimento / desligamento: apaga o template definitivamente (LGPD art. 16 e 18, IX). */
    @Transactional
    public void revogar(Long funcionarioId, String motivo, String ip) {
        obterFuncionario(funcionarioId);
        repo.findByFuncionarioId(funcionarioId).ifPresent(b -> {
            repo.delete(b);
            repo.flush();
            var operador = usuarioLogado.atual();
            auditoria.registrar(new Registro(Evento.REVOGACAO, true, funcionarioId, null,
                    operador != null ? operador.getId() : null, null, null, null, motivo, ip));
        });
    }

    // ------------------------------------------------------------------ verificação
    @Transactional(readOnly = true)
    public Verificacao verificar(Long funcionarioId, List<float[]> amostrasAoVivo) {
        FuncionarioBiometria b = repo.findByFuncionarioId(funcionarioId).orElseThrow(() ->
                new RegraNegocioException("Funcionário sem biometria facial cadastrada. Use a contingência ou cadastre em Funcionários."));
        List<float[]> amostras = validarAmostras(amostrasAoVivo);

        // amostras idênticas bit a bit indicam dado injetado/reenviado, não uma câmera ao vivo
        for (int i = 0; i < amostras.size(); i++)
            for (int j = i + 1; j < amostras.size(); j++)
                if (distancia(amostras.get(i), amostras.get(j)) < 1e-6)
                    return new Verificacao(false, 1, 0, "Amostras idênticas: captura ao vivo não comprovada");

        double soma = 0;
        for (float[] a : amostras) soma += distancia(normalizar(a), b.getDescritor());
        double d = soma / amostras.size();
        double score = Math.max(0, Math.min(1, 1 - d));
        boolean ok = d <= distanciaMaxima;
        return new Verificacao(ok, d, score, ok ? null : "Rosto não reconhecido");
    }

    @Transactional(readOnly = true)
    public boolean pinConfere(Long funcionarioId, String pin) {
        return repo.findByFuncionarioId(funcionarioId)
                .map(b -> b.getPinHash() != null && encoder.matches(pin, b.getPinHash()))
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public boolean possuiPin(Long funcionarioId) {
        return repo.findByFuncionarioId(funcionarioId).map(b -> b.getPinHash() != null).orElse(false);
    }

    public double getScoreDeteccaoMinimo() { return scoreDeteccaoMinimo; }

    // ------------------------------------------------------------------ matemática
    private List<float[]> validarAmostras(List<float[]> amostras) {
        if (amostras == null || amostras.isEmpty()) throw new RegraNegocioException("Nenhuma amostra facial recebida");
        for (float[] a : amostras) {
            if (a == null || a.length != DIMENSOES)
                throw new RegraNegocioException("Descritor facial inválido: esperado " + DIMENSOES + " valores");
            for (float v : a)
                if (!Float.isFinite(v)) throw new RegraNegocioException("Descritor facial inválido");
        }
        return amostras;
    }

    static double distancia(float[] a, float[] b) {
        double s = 0;
        for (int i = 0; i < a.length; i++) { double d = a[i] - b[i]; s += d * d; }
        return Math.sqrt(s);
    }

    static float[] media(List<float[]> l) {
        float[] m = new float[DIMENSOES];
        for (float[] a : l) for (int i = 0; i < DIMENSOES; i++) m[i] += a[i] / l.size();
        return m;
    }

    /** Os descritores do face-api têm norma ≈ 1; normalizar torna a média e a comparação estáveis. */
    static float[] normalizar(float[] v) {
        double n = 0;
        for (float x : v) n += x * x;
        n = Math.sqrt(n);
        if (n == 0) return v.clone();
        float[] out = new float[v.length];
        for (int i = 0; i < v.length; i++) out[i] = (float) (v[i] / n);
        return out;
    }

    private Funcionario obterFuncionario(Long id) {
        return funcionarioRepo.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Funcionário", id));
    }
}
