package br.com.transjobes.epi.repository.frota;

import br.com.transjobes.epi.model.frota.DiarioEntrega;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DiarioEntregaRepository extends JpaRepository<DiarioEntrega, Long> {

    List<DiarioEntrega> findByMesBetween(String inicio, String fim);

    /** Marcações de um mês (yyyy-MM), com a frota já carregada. */
    @EntityGraph(attributePaths = "veiculo")
    List<DiarioEntrega> findByMes(String mes);

    Optional<DiarioEntrega> findByVeiculoIdAndMes(Long veiculoId, String mes);

    void deleteByVeiculoId(Long veiculoId);
}
