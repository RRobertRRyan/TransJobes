package br.com.transjobes.epi.repository;

import br.com.transjobes.epi.model.CatalogoEpi;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CatalogoEpiRepository extends JpaRepository<CatalogoEpi, Long> {

    List<CatalogoEpi> findByAtivoTrue();

    Optional<CatalogoEpi> findByCodigoBarras(String codigoBarras);

    long countByAtivoTrue();
}
