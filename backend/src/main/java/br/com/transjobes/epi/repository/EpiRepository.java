package br.com.transjobes.epi.repository;

import br.com.transjobes.epi.model.Epi;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface EpiRepository extends JpaRepository<Epi, Long> {

    List<Epi> findByAtivoTrueOrderByDescricaoAsc();

    /** Trava a linha do EPI (SELECT ... FOR UPDATE) para reservar/baixar saldo sem corrida entre requisições. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Epi e where e.id = :id")
    Optional<Epi> travar(@Param("id") Long id);

    boolean existsByCodigoIgnoreCaseAndIdNot(String codigo, Long id);

    /** Importação de estoque: o código é a chave (inclui itens excluídos logicamente). */
    List<Epi> findByCodigoIgnoreCase(String codigo);

    /** Todos os códigos, inclusive de itens excluídos (para gerar o próximo código numérico livre). */
    @Query("select e.codigo from Epi e")
    List<String> todosCodigos();

    Optional<Epi> findFirstByDescricaoIgnoreCase(String descricao);

    boolean existsByDescricaoIgnoreCaseAndIdNot(String descricao, Long id);

    Optional<Epi> findFirstByCodigoBarrasAndIdNot(String codigoBarras, Long id);

    List<Epi> findByCatalogoIdInAndAtivoTrue(java.util.Collection<Long> catalogoIds);

    @Query("""
           select e from Epi e
            where e.ativo = true
              and (:busca is null or lower(e.descricao) like lower(concat('%', :busca, '%'))
                   or lower(e.codigo) like lower(concat('%', :busca, '%'))
                   or lower(e.ca) like lower(concat('%', :busca, '%'))
                   or e.codigoBarras = :busca)
              and (:categoria is null or e.categoria = :categoria)
            order by e.descricao
           """)
    List<Epi> buscar(@Param("busca") String busca, @Param("categoria") String categoria);
}
