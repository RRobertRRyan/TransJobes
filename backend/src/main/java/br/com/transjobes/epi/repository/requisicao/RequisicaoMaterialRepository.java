package br.com.transjobes.epi.repository.requisicao;

import br.com.transjobes.epi.model.requisicao.RequisicaoMaterial;
import br.com.transjobes.epi.model.requisicao.RequisicaoMaterial.Status;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface RequisicaoMaterialRepository extends JpaRepository<RequisicaoMaterial, Long> {

    @EntityGraph(attributePaths = {"ordemServico", "ordemServico.veiculo", "funcionarioAutorizado", "retiradoPor"})
    @Query("select r from RequisicaoMaterial r where (:status is null or r.status = :status) "
         + "and (:ordemId is null or r.ordemServico.id = :ordemId) order by r.id desc")
    List<RequisicaoMaterial> buscar(@Param("status") Status status, @Param("ordemId") Long ordemId);

    List<RequisicaoMaterial> findByOrdemServicoIdAndStatus(Long ordemId, Status status);

    List<RequisicaoMaterial> findByOrdemServicoIdAndStatusIn(Long ordemId, java.util.Collection<Status> status);

    /** Valor efetivamente baixado do almoxarifado para a OS (preço congelado na retirada). */
    @Query("select coalesce(sum(r.valorTotal), 0) from RequisicaoMaterial r where r.ordemServico.id = :ordemId and r.status = br.com.transjobes.epi.model.requisicao.RequisicaoMaterial.Status.RETIRADO")
    java.math.BigDecimal somarRetirado(@Param("ordemId") Long ordemId);

    /** Custo estimado (reservado/solicitado) por OS, ao preço atual do cadastro. */
    @Query("select r.ordemServico.id, sum(i.quantidade * i.epi.valorUnitario) from RequisicaoItem i join i.requisicao r "
         + "where r.status in :status group by r.ordemServico.id")
    List<Object[]> estimadoPorOs(@Param("status") java.util.Collection<Status> status);

    boolean existsByOrdemServicoIdAndStatus(Long ordemId, Status status);

    boolean existsByFuncionarioAutorizadoIdOrRetiradoPorId(Long autorizadoId, Long retiradoPorId);

    @Query("select r.ordemServico.id, count(r) from RequisicaoMaterial r where r.status = :status group by r.ordemServico.id")
    List<Object[]> contarPorOs(@Param("status") Status status);
}
