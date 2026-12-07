package br.com.transjobes.epi.repository;

import br.com.transjobes.epi.dto.MovimentacaoFiltro;
import br.com.transjobes.epi.model.Movimentacao;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;

/** Filtros dinâmicos de movimentações usados nas listagens e dashboards. */
public final class MovimentacaoSpecs {

    private MovimentacaoSpecs() {}

    public static Specification<Movimentacao> comFiltro(MovimentacaoFiltro f) {
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (f.inicio() != null) p.add(cb.greaterThanOrEqualTo(root.get("data"), f.inicio()));
            if (f.fim() != null) p.add(cb.lessThanOrEqualTo(root.get("data"), f.fim()));
            if (f.tipos() != null && !f.tipos().isEmpty()) p.add(root.get("tipo").in(f.tipos()));
            if (f.epiId() != null) p.add(cb.equal(root.get("epi").get("id"), f.epiId()));
            if (f.funcionarioId() != null) p.add(cb.equal(root.get("funcionario").get("id"), f.funcionarioId()));
            if (f.categoria() != null && !f.categoria().isBlank())
                p.add(cb.equal(root.get("epi").get("categoria"), f.categoria()));
            if (f.busca() != null && !f.busca().isBlank()) {
                String like = "%" + f.busca().toLowerCase() + "%";
                var func = root.join("funcionario", jakarta.persistence.criteria.JoinType.LEFT);
                p.add(cb.or(
                        cb.like(cb.lower(root.get("epi").get("descricao")), like),
                        cb.like(cb.lower(func.get("nome")), like),
                        cb.like(cb.lower(root.get("documento")), like),
                        cb.like(cb.lower(root.get("fornecedor")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
    }
}
