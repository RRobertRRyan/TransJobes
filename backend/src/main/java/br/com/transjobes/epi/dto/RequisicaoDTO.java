package br.com.transjobes.epi.dto;

import br.com.transjobes.epi.model.biometria.BiometriaLog;
import br.com.transjobes.epi.model.requisicao.MetodoValidacao;
import br.com.transjobes.epi.model.requisicao.RequisicaoItem;
import br.com.transjobes.epi.model.requisicao.RequisicaoMaterial;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Requisição de materiais de uma OS e retirada no almoxarifado. */
public final class RequisicaoDTO {

    private RequisicaoDTO() {}

    // ------------------------------------------------------------ criação (enviada junto com a OS)
    public record ItemRequest(@NotNull Long epiId, @NotNull @Positive @Max(9999) Integer quantidade) {}

    /**
     * @param funcionarioAutorizadoId colaborador que poderá retirar; null = qualquer funcionário ativo com biometria
     */
    public record NovaRequest(
            @NotEmpty @Size(max = 50) List<@Valid ItemRequest> itens,
            Long funcionarioAutorizadoId,
            @Size(max = 255) String observacoes) {}

    /** Requisição criada depois da abertura, na tela da OS (POST /api/requisicoes). */
    public record NovaParaOsRequest(
            @NotNull Long ordemServicoId,
            @NotEmpty @Size(max = 50) List<@Valid ItemRequest> itens,
            Long funcionarioAutorizadoId,
            @Size(max = 255) String observacoes) {

        public NovaRequest semOs() { return new NovaRequest(itens, funcionarioAutorizadoId, observacoes); }
    }

    /** Motivo de rejeição/cancelamento. */
    public record MotivoRequest(@Size(max = 255) String motivo) {}

    // ------------------------------------------------------------ retirada
    /**
     * @param amostras            descritores capturados ao vivo (mín. 2, poses diferentes)
     * @param scoreDeteccao       menor confiança de detecção entre as amostras
     * @param vivacidadeAprovada  resultado do desafio de movimento feito no navegador
     */
    public record RetiradaFacialRequest(
            @NotNull Long funcionarioId,
            @NotNull @Size(min = 2, max = 8) List<float[]> amostras,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double scoreDeteccao,
            @NotNull Boolean vivacidadeAprovada) {}

    public record RetiradaContingenciaRequest(
            @NotNull Long funcionarioId,
            @NotBlank @Pattern(regexp = "\\d{4,6}", message = "deve ter de 4 a 6 dígitos") String pin,
            @NotBlank @Email String supervisorEmail,
            @NotBlank String supervisorSenha,
            @NotBlank @Size(min = 10, max = 255, message = "descreva o motivo (mín. 10 caracteres)") String justificativa) {}

    /** Resultado da tentativa: falha de reconhecimento NÃO é erro HTTP, é um resultado esperado. */
    public record ResultadoRetirada(
            boolean aprovado, String mensagem, BigDecimal score, Integer tentativasRestantes, Response requisicao) {}

    // ------------------------------------------------------------ respostas
    public record ItemResponse(
            Long id, Long epiId, String epiCodigo, String epiDescricao, String epiCa, Integer quantidade,
            Integer saldoAtual, BigDecimal valorUnitario, BigDecimal valorTotal, Long movimentacaoId) {

        static ItemResponse of(RequisicaoItem i) {
            var e = i.getEpi();
            // antes da retirada mostra o preço atual (estimativa); depois, o preço congelado
            BigDecimal vu = i.getValorUnitario() != null ? i.getValorUnitario() : e.getValorUnitario();
            return new ItemResponse(i.getId(), e.getId(), e.getCodigo(), e.getDescricao(), e.getCa(), i.getQuantidade(),
                    e.getSaldoAtual(), vu, vu.multiply(BigDecimal.valueOf(i.getQuantidade())),
                    i.getMovimentacao() != null ? i.getMovimentacao().getId() : null);
        }
    }

    public record Response(
            Long id, Long ordemServicoId, Integer osNumero, String osDescricao, String osStatus, String equipamento,
            RequisicaoMaterial.Status status,
            Long funcionarioAutorizadoId, String funcionarioAutorizadoNome, String funcionarioAutorizadoMatricula,
            String observacoes, String criadoPor, LocalDateTime criadoEm,
            List<ItemResponse> itens, BigDecimal valorEstimado,
            LocalDateTime retiradoEm, Long retiradoPorId, String retiradoPorNome, MetodoValidacao metodoValidacao,
            BigDecimal scoreBiometrico, String atendidoPor, String autorizadoPor, String justificativa,
            BigDecimal valorTotal, LocalDateTime canceladoEm,
            String retiradoPorMatricula, String canceladoPor, String motivoCancelamento,
            String analisadoPor, LocalDateTime analisadoEm, String atualizadoPor, LocalDateTime atualizadoEm) {

        public static Response of(RequisicaoMaterial r) {
            var o = r.getOrdemServico();
            var fa = r.getFuncionarioAutorizado();
            var rp = r.getRetiradoPor();
            var itens = r.getItens().stream().map(ItemResponse::of).toList();
            var estimado = itens.stream().map(ItemResponse::valorTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
            return new Response(r.getId(), o.getId(), o.getNumero(), o.getDescricao(), o.getStatus().name(),
                    "F-" + o.getVeiculo().getFrotaNumero() + " · " + o.getVeiculo().getEquipamento(),
                    r.getStatus(),
                    fa != null ? fa.getId() : null, fa != null ? fa.getNome() : null, fa != null ? fa.getMatricula() : null,
                    r.getObservacoes(), r.getCriadoPor() != null ? r.getCriadoPor().getNome() : null, r.getCriadoEm(),
                    itens, estimado,
                    r.getRetiradoEm(), rp != null ? rp.getId() : null, rp != null ? rp.getNome() : null,
                    r.getMetodoValidacao(), r.getScoreBiometrico(),
                    r.getAtendidoPor() != null ? r.getAtendidoPor().getNome() : null,
                    r.getAutorizadoPor() != null ? r.getAutorizadoPor().getNome() : null,
                    r.getJustificativa(), r.getValorTotal(), r.getCanceladoEm(),
                    rp != null ? rp.getMatricula() : null,
                    r.getCanceladoPor() != null ? r.getCanceladoPor().getNome() : null, r.getMotivoCancelamento(),
                    r.getAnalisadoPor() != null ? r.getAnalisadoPor().getNome() : null, r.getAnalisadoEm(),
                    r.getAtualizadoPor() != null ? r.getAtualizadoPor().getNome() : null, r.getAtualizadoEm());
        }
    }

    public record LogResponse(
            Long id, LocalDateTime dataHora, BiometriaLog.Evento evento, boolean sucesso, Long funcionarioId,
            BigDecimal score, BigDecimal distancia, String motivo, String ip) {

        public static LogResponse of(BiometriaLog l) {
            return new LogResponse(l.getId(), l.getDataHora(), l.getEvento(), l.getSucesso(), l.getFuncionarioId(),
                    l.getScore(), l.getDistancia(), l.getMotivo(), l.getIp());
        }
    }
}
