package br.com.transjobes.epi.repository;

import br.com.transjobes.epi.model.Movimentacao;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;

public interface MovimentacaoRepository extends JpaRepository<Movimentacao, Long>,
        JpaSpecificationExecutor<Movimentacao> {

    @Override
    @EntityGraph(attributePaths = {"epi", "funcionario", "registradoPor", "ordemServico"})
    List<Movimentacao> findAll(Specification<Movimentacao> spec, Sort sort);

    boolean existsByEpiId(Long epiId);

    /** Importação de entradas: a mesma NF/documento não pode ser lançada duas vezes para o mesmo item. */
    boolean existsByTipoAndEpiIdAndDocumentoIgnoreCase(br.com.transjobes.epi.model.TipoMovimentacao tipo, Long epiId, String documento);

    boolean existsByFuncionarioId(Long funcionarioId);
}
