package br.com.transjobes.epi.repository.frota;

import br.com.transjobes.epi.model.frota.OrdemServico;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface OrdemServicoRepository extends JpaRepository<OrdemServico, Long> {

    @Override
    @EntityGraph(attributePaths = "veiculo")
    List<OrdemServico> findAll();

    boolean existsByNumeroAndIdNot(Integer numero, Long id);

    boolean existsByVeiculoId(Long veiculoId);

    @Query("select coalesce(max(o.numero), 0) from OrdemServico o")
    int maiorNumero();

    java.util.Optional<OrdemServico> findFirstByNumero(Integer numero);
}
