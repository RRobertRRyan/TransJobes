package br.com.transjobes.epi.dto;

import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.model.StatusEstoque;
import br.com.transjobes.epi.security.Visibilidade;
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
            @Size(max = 255) String observacoes,
            /** null = mantém o atual (ex.: importação de planilha); "" = remove. */
            @Size(max = 64) String codigoBarras,
            /** Item do Book Rumo. null = mantém o vínculo atual; 0 = remove o vínculo. */
            Long catalogoId) {

        /** Cadastro sem código de barras nem vínculo com o book (mantém os atuais numa atualização). */
        public Request(String codigo, String descricao, String categoria, String ca, LocalDate validadeCa,
                       Integer estoqueMinimo, Integer estoqueMaximo, BigDecimal valorUnitario, String observacoes) {
            this(codigo, descricao, categoria, ca, validadeCa, estoqueMinimo, estoqueMaximo, valorUnitario, observacoes, null, null);
        }
    }

    public record Response(
            Long id, String codigo, String descricao, String categoria, String ca, LocalDate validadeCa,
            Integer estoqueMinimo, Integer estoqueMaximo, BigDecimal valorUnitario, Integer saldoAtual,
            Integer saldoReservado, Integer saldoDisponivel, BigDecimal valorEmEstoque, StatusEstoque status, boolean caVencido, String observacoes,
            String codigoBarras, Long catalogoId) {

        public static Response of(Epi e) {
            boolean vencido = e.getValidadeCa() != null && e.getValidadeCa().isBefore(LocalDate.now());
            // ENCARREGADO: só dados operacionais (código, descrição, CA, saldo). Sem preço, valor em estoque e
            // observações internas (podem citar fornecedor/nota fiscal).
            boolean valores = Visibilidade.podeVerValores();
            return new Response(e.getId(), e.getCodigo(), e.getDescricao(), e.getCategoria(), e.getCa(),
                    e.getValidadeCa(), e.getEstoqueMinimo(), e.getEstoqueMaximo(), valores ? e.getValorUnitario() : null,
                    e.getSaldoAtual(), e.getSaldoReservado(), e.getSaldoDisponivel(),
                    valores ? e.getValorUnitario().multiply(BigDecimal.valueOf(Math.max(0, e.getSaldoAtual()))) : null,
                    e.getStatus(), vencido, valores ? e.getObservacoes() : null,
                    e.getCodigoBarras(), e.getCatalogoId());
        }
    }
}
