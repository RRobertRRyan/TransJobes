package br.com.transjobes.epi.dto;

import br.com.transjobes.epi.model.Movimentacao;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.model.requisicao.MetodoValidacao;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public final class MovimentacaoDTO {

    private MovimentacaoDTO() {}

    public record Request(
            @NotNull @PastOrPresent LocalDate data,
            @NotNull TipoMovimentacao tipo,
            @NotNull Long epiId,
            Long funcionarioId,
            @NotNull @Positive Integer quantidade,
            @PositiveOrZero BigDecimal valorUnitario,
            @Size(max = 40) String documento,
            @Size(max = 120) String fornecedor,
            @Size(max = 255) String observacoes) {}

    public record Response(
            Long id, LocalDate data, TipoMovimentacao tipo,
            Long epiId, String epiCodigo, String epiDescricao, String epiCa, String categoria,
            Long funcionarioId, String funcionarioNome, String funcionarioMatricula,
            Integer quantidade, BigDecimal valorUnitario, BigDecimal valorTotal,
            String documento, String fornecedor, String observacoes, String registradoPor,
            Long ordemServicoId, Integer osNumero, Long requisicaoId, MetodoValidacao metodoValidacao,
            BigDecimal scoreBiometrico, LocalDateTime criadoEm) {

        public static Response of(Movimentacao m) {
            var e = m.getEpi();
            var f = m.getFuncionario();
            var os = m.getOrdemServico();
            return new Response(m.getId(), m.getData(), m.getTipo(),
                    e.getId(), e.getCodigo(), e.getDescricao(), e.getCa(), e.getCategoria(),
                    f != null ? f.getId() : null, f != null ? f.getNome() : null, f != null ? f.getMatricula() : null,
                    m.getQuantidade(), m.getValorUnitario(), m.getValorTotal(),
                    m.getDocumento(), m.getFornecedor(), m.getObservacoes(),
                    m.getRegistradoPor() != null ? m.getRegistradoPor().getNome() : null,
                    os != null ? os.getId() : null, os != null ? os.getNumero() : null,
                    m.getRequisicao() != null ? m.getRequisicao().getId() : null,
                    m.getMetodoValidacao(), m.getScoreBiometrico(), m.getCriadoEm());
        }
    }
}
