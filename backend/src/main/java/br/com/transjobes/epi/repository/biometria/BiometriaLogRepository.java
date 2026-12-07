package br.com.transjobes.epi.repository.biometria;

import br.com.transjobes.epi.model.biometria.BiometriaLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface BiometriaLogRepository extends JpaRepository<BiometriaLog, Long> {

    long countByRequisicaoIdAndEventoAndSucessoFalseAndDataHoraAfter(
            Long requisicaoId, BiometriaLog.Evento evento, LocalDateTime desde);

    List<BiometriaLog> findByRequisicaoIdOrderByDataHoraDesc(Long requisicaoId);
}
