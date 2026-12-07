package br.com.transjobes.epi.repository.frota;

import br.com.transjobes.epi.model.frota.Veiculo;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VeiculoRepository extends JpaRepository<Veiculo, Long> {

    boolean existsByFrotaNumeroAndIdNot(String frotaNumero, Long id);

    boolean existsByPlacaIgnoreCaseAndIdNot(String placa, Long id);
}
