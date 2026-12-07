package br.com.transjobes.epi.service.biometria;

import br.com.transjobes.epi.model.biometria.BiometriaLog;
import br.com.transjobes.epi.repository.biometria.BiometriaLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Grava a trilha de auditoria em transação PRÓPRIA (REQUIRES_NEW): uma tentativa que falha
 * e faz rollback da retirada continua registrada.
 */
@Service
@RequiredArgsConstructor
public class AuditoriaBiometricaService {

    private final BiometriaLogRepository repo;

    public record Registro(BiometriaLog.Evento evento, boolean sucesso, Long funcionarioId, Long requisicaoId,
                           Long usuarioId, Long supervisorId, Double score, Double distancia, String motivo, String ip) {}

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrar(Registro r) {
        BiometriaLog l = new BiometriaLog();
        l.setEvento(r.evento());
        l.setSucesso(r.sucesso());
        l.setFuncionarioId(r.funcionarioId());
        l.setRequisicaoId(r.requisicaoId());
        l.setUsuarioId(r.usuarioId());
        l.setSupervisorId(r.supervisorId());
        l.setScore(r.score() == null ? null : BigDecimal.valueOf(r.score()).setScale(4, RoundingMode.HALF_UP));
        l.setDistancia(r.distancia() == null ? null : BigDecimal.valueOf(r.distancia()).setScale(4, RoundingMode.HALF_UP));
        l.setMotivo(r.motivo() == null ? null : r.motivo().substring(0, Math.min(255, r.motivo().length())));
        l.setIp(r.ip());
        repo.save(l);
    }
}
