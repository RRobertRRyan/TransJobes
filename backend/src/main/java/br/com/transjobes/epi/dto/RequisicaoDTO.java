package br.com.transjobes.epi.dto;

import br.com.transjobes.epi.model.biometria.BiometriaLog;
import br.com.transjobes.epi.model.requisicao.MetodoValidacao;
import br.com.transjobes.epi.model.requisicao.RequisicaoAnexo;
import br.com.transjobes.epi.model.requisicao.RequisicaoItem;
import br.com.transjobes.epi.model.requisicao.RequisicaoMaterial;
import br.com.transjobes.epi.security.Visibilidade;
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

    /**
     * Solicitação de equipe feita pelo ENCARREGADO (sem OS). As fotos chegam na mesma requisição multipart.
     * @param funcionarioId colaborador da equipe que vai receber o EPI/material (obrigatório)
     */
    public record SolicitacaoEquipeRequest(
            @NotEmpty @Size(max = 50) List<@Valid ItemRequest> itens,
            @NotNull Long funcionarioId,
            @NotNull RequisicaoMaterial.Tipo tipo,
            @Size(max = 255) String observacoes) {

        public NovaRequest comoNova() { return new NovaRequest(itens, funcionarioId, observacoes); }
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

        static ItemResponse of(RequisicaoItem i, boolean valores) {
            var e = i.getEpi();
            // antes da retirada mostra o preço atual (estimativa); depois, o preço congelado
            BigDecimal vu = i.getValorUnitario() != null ? i.getValorUnitario() : e.getValorUnitario();
            BigDecimal total = vu.multiply(BigDecimal.valueOf(i.getQuantidade()));
            return new ItemResponse(i.getId(), e.getId(), e.getCodigo(), e.getDescricao(), e.getCa(), i.getQuantidade(),
                    e.getSaldoAtual(), valores ? vu : null, valores ? total : null,
                    i.getMovimentacao() != null ? i.getMovimentacao().getId() : null);
        }
    }

    /** Metadados da foto; o arquivo é baixado em GET /api/requisicoes/{id}/anexos/{anexoId} (autenticado). */
    public record AnexoResponse(Long id, String nomeOriginal, String contentType, long tamanhoBytes,
                                LocalDateTime enviadoEm, String enviadoPor) {
        static AnexoResponse of(RequisicaoAnexo a) {
            return new AnexoResponse(a.getId(), a.getNomeOriginal(), a.getContentType(), a.getTamanhoBytes(),
                    a.getEnviadoEm(), a.getEnviadoPor() != null ? a.getEnviadoPor().getNome() : null);
        }
    }

    /**
     * Para o ENCARREGADO os campos de valor (valorUnitario, valorTotal, valorEstimado) e o score biométrico vêm
     * null: a regra é aplicada aqui, no servidor, e não só escondida na tela.
     * Pedido de equipe (sem OS): ordemServicoId, osNumero, osDescricao, osStatus e equipamento vêm null.
     */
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
            String analisadoPor, LocalDateTime analisadoEm, String atualizadoPor, LocalDateTime atualizadoEm,
            String setor, RequisicaoMaterial.Tipo tipo, List<AnexoResponse> anexos) {

        public static Response of(RequisicaoMaterial r) {
            boolean valores = Visibilidade.podeVerValores();
            var o = r.getOrdemServico();
            var fa = r.getFuncionarioAutorizado();
            var rp = r.getRetiradoPor();
            var itens = r.getItens().stream().map(i -> ItemResponse.of(i, valores)).toList();
            var estimado = valores
                    ? itens.stream().map(ItemResponse::valorTotal).reduce(BigDecimal.ZERO, BigDecimal::add) : null;
            return new Response(r.getId(),
                    o != null ? o.getId() : null, o != null ? o.getNumero() : null, o != null ? o.getDescricao() : null,
                    o != null ? o.getStatus().name() : null,
                    o != null ? "F-" + o.getVeiculo().getFrotaNumero() + " · " + o.getVeiculo().getEquipamento() : null,
                    r.getStatus(),
                    fa != null ? fa.getId() : null, fa != null ? fa.getNome() : null, fa != null ? fa.getMatricula() : null,
                    r.getObservacoes(), r.getCriadoPor() != null ? r.getCriadoPor().getNome() : null, r.getCriadoEm(),
                    itens, estimado,
                    r.getRetiradoEm(), rp != null ? rp.getId() : null, rp != null ? rp.getNome() : null,
                    r.getMetodoValidacao(), valores ? r.getScoreBiometrico() : null,
                    r.getAtendidoPor() != null ? r.getAtendidoPor().getNome() : null,
                    r.getAutorizadoPor() != null ? r.getAutorizadoPor().getNome() : null,
                    r.getJustificativa(), valores ? r.getValorTotal() : null, r.getCanceladoEm(),
                    rp != null ? rp.getMatricula() : null,
                    r.getCanceladoPor() != null ? r.getCanceladoPor().getNome() : null, r.getMotivoCancelamento(),
                    r.getAnalisadoPor() != null ? r.getAnalisadoPor().getNome() : null, r.getAnalisadoEm(),
                    r.getAtualizadoPor() != null ? r.getAtualizadoPor().getNome() : null, r.getAtualizadoEm(),
                    r.getSetor(), r.getTipo(), r.getAnexos().stream().map(AnexoResponse::of).toList());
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
