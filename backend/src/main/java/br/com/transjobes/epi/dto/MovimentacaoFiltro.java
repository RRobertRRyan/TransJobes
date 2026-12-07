package br.com.transjobes.epi.dto;

import br.com.transjobes.epi.model.TipoMovimentacao;

import java.time.LocalDate;
import java.util.List;

/** Filtros aceitos pelas listagens e pelos dashboards. Todos opcionais. */
public record MovimentacaoFiltro(
        LocalDate inicio,
        LocalDate fim,
        List<TipoMovimentacao> tipos,
        Long epiId,
        Long funcionarioId,
        String categoria,
        String busca) {
}
