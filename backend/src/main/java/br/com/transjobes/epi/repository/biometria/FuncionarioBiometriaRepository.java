package br.com.transjobes.epi.repository.biometria;

import br.com.transjobes.epi.model.biometria.FuncionarioBiometria;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface FuncionarioBiometriaRepository extends JpaRepository<FuncionarioBiometria, Long> {

    Optional<FuncionarioBiometria> findByFuncionarioId(Long funcionarioId);

    boolean existsByFuncionarioId(Long funcionarioId);

    /** Só metadados (sem o descritor) para marcar quem tem biometria na listagem de funcionários. */
    @Query("select b.funcionario.id as funcionarioId, coalesce(b.atualizadoEm, b.criadoEm) as atualizadoEm "
         + "from FuncionarioBiometria b")
    List<Resumo> listarResumo();

    interface Resumo {
        Long getFuncionarioId();
        LocalDateTime getAtualizadoEm();
    }
}
