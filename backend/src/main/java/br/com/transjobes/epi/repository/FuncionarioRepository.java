package br.com.transjobes.epi.repository;

import br.com.transjobes.epi.model.Funcionario;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FuncionarioRepository extends JpaRepository<Funcionario, Long> {

    boolean existsByMatriculaAndIdNot(String matricula, Long id);

    boolean existsByCpfAndIdNot(String cpf, Long id);

    /** Importação de colaboradores: a matrícula é a chave. */
    java.util.Optional<Funcionario> findByMatricula(String matricula);

    /** CPF já cadastrado em outro colaborador, com ou sem máscara. */
    @Query("select count(f) > 0 from Funcionario f where f.id <> :id and (f.cpf = :formatado or f.cpf = :digitos)")
    boolean cpfEmUso(@Param("formatado") String formatado, @Param("digitos") String digitos, @Param("id") Long id);

    /** Importação: colaborador pelo CPF, com ou sem máscara. */
    @Query("select f from Funcionario f where f.cpf = :formatado or f.cpf = :digitos")
    List<Funcionario> porCpf(@Param("formatado") String formatado, @Param("digitos") String digitos);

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
