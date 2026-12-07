package br.com.transjobes.epi.repository.frota;

import br.com.transjobes.epi.model.frota.DiarioEntrega;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DiarioEntregaRepository extends JpaRepository<DiarioEntrega, Long> {

    List<DiarioEntrega> findByMesBetween(String inicio, String fim);

    Optional<DiarioEntrega> findByVeiculoIdAndMes(Long veiculoId, String mes);

    void deleteByVeiculoId(Long veiculoId);
}
