package br.com.transjobes.epi.repository.frota;

import br.com.transjobes.epi.model.frota.DiarioBordo;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface DiarioBordoRepository extends JpaRepository<DiarioBordo, Long> {

    @EntityGraph(attributePaths = {"veiculo", "funcionario"})
    @Query("""
           select d from DiarioBordo d
            where (:inicio is null or d.data >= :inicio)
              and (:fim is null or d.data <= :fim)
              and (:veiculoId is null or d.veiculo.id = :veiculoId)
            order by d.data desc, d.id desc
           """)
    List<DiarioBordo> buscar(@Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim,
                             @Param("veiculoId") Long veiculoId);

    boolean existsByVeiculoId(Long veiculoId);

    /** Importação de planilha: frota, data, saída e origem de todos os lançamentos (para não lançar de novo). */
    @Query("select d.veiculo.id, d.data, d.medidorSaida, d.origem from DiarioBordo d")
    List<Object[]> chavesImportacao();

    Optional<DiarioBordo> findFirstByVeiculoIdOrderByDataDescIdDesc(Long veiculoId);

    /** Último lançamento da frota antes de uma data (sugere a saída do 1º dia do mês). */
    Optional<DiarioBordo> findFirstByVeiculoIdAndDataBeforeOrderByDataDescIdDesc(Long veiculoId, LocalDate data);
}
