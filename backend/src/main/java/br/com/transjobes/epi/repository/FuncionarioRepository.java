package br.com.transjobes.epi.repository;

import br.com.transjobes.epi.model.Funcionario;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FuncionarioRepository extends JpaRepository<Funcionario, Long> {

    boolean existsByMatriculaAndIdNot(String matricula, Long id);

    boolean existsByCpfAndIdNot(String cpf, Long id);

    @Query("""
           select f from Funcionario f
            where (:ativo is null or f.ativo = :ativo)
              and (:busca is null or lower(f.nome) like lower(concat('%', :busca, '%'))
                   or f.matricula like concat('%', :busca, '%'))
              and (:cargo is null or f.cargo = :cargo)
            order by f.nome
           """)
    List<Funcionario> buscar(@Param("busca") String busca,
                             @Param("cargo") String cargo,
                             @Param("ativo") Boolean ativo);
}
