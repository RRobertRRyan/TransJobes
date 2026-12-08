package br.com.transjobes.epi.repository;

import br.com.transjobes.epi.model.Usuario;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UsuarioRepository extends JpaRepository<Usuario, Long> {
    Optional<Usuario> findByEmailIgnoreCase(String email);

    @org.springframework.data.jpa.repository.Query(
            "select distinct u.setor from Usuario u where u.perfil = br.com.transjobes.epi.model.Usuario.Perfil.ENCARREGADO and u.setor is not null")
    java.util.List<String> setoresDeEncarregados();

    /** Filtro "encarregado solicitante" do relatório de saídas. */
    java.util.List<Usuario> findByPerfilOrderByNomeAsc(Usuario.Perfil perfil);
}
