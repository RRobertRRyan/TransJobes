package br.com.transjobes.epi.dto;

import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.model.StatusEstoque;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class EpiDTO {

    private EpiDTO() {}

    public record Request(
            @NotBlank @Size(max = 20) String codigo,
            @NotBlank @Size(max = 120) String descricao,
            @NotBlank @Size(max = 60) String categoria,
            @Size(max = 20) String ca,
            LocalDate validadeCa,
            @NotNull @PositiveOrZero Integer estoqueMinimo,
            @NotNull @PositiveOrZero Integer estoqueMaximo,
            @NotNull @PositiveOrZero BigDecimal valorUnitario,
            @Size(max = 255) String observacoes) {}

    public record Response(
            Long id, String codigo, String descricao, String categoria, String ca, LocalDate validadeCa,
            Integer estoqueMinimo, Integer estoqueMaximo, BigDecimal valorUnitario, Integer saldoAtual,
            Integer saldoReservado, Integer saldoDisponivel, BigDecimal valorEmEstoque, StatusEstoque status, boolean caVencido, String observacoes) {

        public static Response of(Epi e) {
            boolean vencido = e.getValidadeCa() != null && e.getValidadeCa().isBefore(LocalDate.now());
            return new Response(e.getId(), e.getCodigo(), e.getDescricao(), e.getCategoria(), e.getCa(),
                    e.getValidadeCa(), e.getEstoqueMinimo(), e.getEstoqueMaximo(), e.getValorUnitario(),
                    e.getSaldoAtual(), e.getSaldoReservado(), e.getSaldoDisponivel(), e.getValorUnitario().multiply(BigDecimal.valueOf(Math.max(0, e.getSaldoAtual()))),
                    e.getStatus(), vencido, e.getObservacoes());
        }
    }
}
