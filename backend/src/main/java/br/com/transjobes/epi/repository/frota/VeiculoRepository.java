package br.com.transjobes.epi.repository.frota;

import br.com.transjobes.epi.model.frota.Veiculo;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VeiculoRepository extends JpaRepository<Veiculo, Long> {

    boolean existsByFrotaNumeroAndIdNot(String frotaNumero, Long id);

    boolean existsByPlacaIgnoreCaseAndIdNot(String placa, Long id);

    /** Importação de planilha: a frota nº é a chave; a placa (sem máscara), a segunda. */
    java.util.Optional<Veiculo> findFirstByFrotaNumeroIgnoreCase(String frotaNumero);

    java.util.Optional<Veiculo> findFirstByPlacaIgnoreCase(String placa);
}
