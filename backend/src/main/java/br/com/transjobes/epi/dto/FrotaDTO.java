package br.com.transjobes.epi.dto;

import br.com.transjobes.epi.dto.DashboardDTO.ItemRanking;
import br.com.transjobes.epi.model.frota.*;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** DTOs do módulo de Gestão de Frotas. */
public final class FrotaDTO {

    private FrotaDTO() {}

    // ------------------------------------------------------------ Veículos e máquinas
    public record VeiculoRequest(
            @NotBlank @Size(max = 10) String frotaNumero,
            @NotNull TipoVeiculo tipo,
            @NotBlank @Size(max = 120) String equipamento,
            @Size(max = 60) String marca,
            @Size(max = 60) String modelo,
            @Min(1950) @Max(2100) Integer anoFabricacao,
            @Size(max = 10) String placa,
            Boolean ativo,
            @PositiveOrZero Double medidorAtual,
            LocalDate dataUltimaRevisao,
            @PositiveOrZero Double medidorUltimaRevisao,
            @Positive Integer intervaloRevisao,
            @Positive Integer validadeRevisaoMeses,
            @Size(max = 255) String observacoes) {}

    public record VeiculoResponse(
            Long id, String frotaNumero, TipoVeiculo tipo, String unidade, String equipamento, String marca,
            String modelo, Integer anoFabricacao, String placa, Boolean ativo, Double medidorAtual,
            LocalDate dataUltimaRevisao, Double medidorUltimaRevisao, Integer intervaloRevisao,
            Integer validadeRevisaoMeses, Double medidorProximaRevisao, LocalDate validadeRevisao,
            Long diasParaVencer, StatusRevisao statusRevisao, String observacoes, Map<String, Boolean> diarios) {

        public static VeiculoResponse of(Veiculo v, Map<String, Boolean> diarios) {
            return new VeiculoResponse(v.getId(), v.getFrotaNumero(), v.getTipo(), v.getTipo().getUnidade(),
                    v.getEquipamento(), v.getMarca(), v.getModelo(), v.getAnoFabricacao(), v.getPlaca(), v.getAtivo(),
                    v.getMedidorAtual(), v.getDataUltimaRevisao(), v.getMedidorUltimaRevisao(), v.getIntervaloRevisao(),
                    v.getValidadeRevisaoMeses(), v.getMedidorProximaRevisao(), v.getValidadeRevisao(),
                    v.getDiasParaVencer(), v.getStatusRevisao(), v.getObservacoes(), diarios);
        }
    }

    /** Registrar uma revisão preventiva realizada. */
    public record RevisaoRequest(@NotNull @PastOrPresent LocalDate data, @NotNull @PositiveOrZero Double medidor) {}

    // ------------------------------------------------------------ Diário de bordo (saída / retorno)
    public record DiarioRequest(
            @NotNull @PastOrPresent LocalDate data,
            @NotNull Long veiculoId,
            Long funcionarioId,
            @Size(max = 120) String motoristaNome,
            @NotNull @PositiveOrZero Double medidorSaida,
            @PositiveOrZero Double medidorRetorno,
            @Size(max = 255) String destino,
            @PositiveOrZero Double litros,
            @PositiveOrZero BigDecimal valorCombustivel,
            @Size(max = 255) String observacoes,
            @Size(max = 120) String assinatura) {}

    public record DiarioResponse(
            Long id, LocalDate data, Long veiculoId, String frotaNumero, String equipamento, TipoVeiculo tipo,
            String unidade, String placa, Long funcionarioId, String motorista, Double medidorSaida,
            Double medidorRetorno, Double rodado, String destino, Double litros, BigDecimal valorCombustivel,
            String origem, boolean emUso, String observacoes, String assinatura) {

        public static DiarioResponse of(DiarioBordo d) {
            var v = d.getVeiculo();
            var f = d.getFuncionario();
            return new DiarioResponse(d.getId(), d.getData(), v.getId(), v.getFrotaNumero(), v.getEquipamento(),
                    v.getTipo(), v.getTipo().getUnidade(), v.getPlaca(), f != null ? f.getId() : null,
                    f != null ? f.getNome() : d.getMotoristaNome(), d.getMedidorSaida(), d.getMedidorRetorno(),
                    d.getRodado(), d.getDestino(), d.getLitros(), d.getValorCombustivel(), d.getOrigem(),
                    d.getMedidorRetorno() == null, d.getObservacoes(), d.getAssinatura());
        }
    }

    // ------------------------------------------------------------ Diário de bordo mensal (lote)
    /**
     * Uma linha da grade mensal. {@code id} preenchido = lançamento existente: atualiza, ou exclui se a
     * linha vier sem conteúdo (sem saída, chegada, abastecimento, assinatura nem descrição).
     */
    public record DiarioMensalLinha(
            Long id,
            @NotNull @Min(1) @Max(31) Integer dia,
            @PositiveOrZero Double medidorSaida,
            @PositiveOrZero Double medidorRetorno,
            @PositiveOrZero Double litros,
            @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal valorCombustivel,
            @Size(max = 120) String assinatura,
            @Size(max = 255) String descricao) {

        public boolean semConteudo() {
            return medidorSaida == null && medidorRetorno == null
                    && (litros == null || litros == 0) && (valorCombustivel == null || valorCombustivel.signum() == 0)
                    && (assinatura == null || assinatura.isBlank()) && (descricao == null || descricao.isBlank());
        }
    }

    /** Grade mensal enviada de uma vez: cabeçalho (mês, frota, motorista) + linhas alteradas. */
    public record DiarioMensalRequest(
            @NotNull Long veiculoId,
            @NotBlank @Pattern(regexp = "\\d{4}-\\d{2}", message = "use o formato yyyy-MM") String mes,
            Long funcionarioId,
            @Size(max = 120) String motoristaNome,
            @NotNull @Size(max = 200) List<@NotNull @jakarta.validation.Valid DiarioMensalLinha> linhas) {}

    /** Diário mensal de uma frota: cabeçalho + lançamentos diários do mês. */
    public record DiarioMensal(
            String mes, Long veiculoId, String frotaNumero, String equipamento, String modelo, String placa,
            TipoVeiculo tipo, String unidade, Long funcionarioId, String motorista,
            /** último km/horímetro antes do mês: sugere a saída do primeiro dia */
            Double medidorAnterior,
            List<DiarioResponse> lancamentos,
            /** resumos mensais migrados da planilha nesse mês (não editáveis na grade) */
            long consolidados) {}

    public record ResultadoDiarioMensal(int criados, int atualizados, int excluidos, DiarioMensal diario) {}

    // ------------------------------------------------------------ Ordens de serviço
    public record OrdemRequest(
            Integer numero,
            @NotNull @PastOrPresent LocalDate dataAbertura,
            @NotBlank @Size(max = 120) String solicitante,
            @NotBlank @Size(max = 255) String descricao,
            @NotNull Long veiculoId,
            OrdemServico.Tipo tipo,
            OrdemServico.Status status,
            @Min(1) @Max(3) Integer prioridade,
            LocalDate dataConclusao,
            /** Compras externas/avulsas. O custo total de peças é calculado (externo + baixado do almoxarifado). */
            @PositiveOrZero BigDecimal custoPecasExterno,
            @PositiveOrZero BigDecimal custoMaoObra,
            @Size(max = 255) String observacoes,
            /** Opcional: nova requisição de materiais/peças/EPIs criada junto com o salvamento da OS. */
            @jakarta.validation.Valid RequisicaoDTO.NovaRequest requisicao) {}

    public record OrdemResponse(
            Long id, Integer numero, LocalDate dataAbertura, long diasAberto, String solicitante, String descricao,
            Long veiculoId, String frotaNumero, String equipamento, OrdemServico.Tipo tipo, OrdemServico.Status status,
            Integer prioridade, LocalDate dataConclusao, BigDecimal custoPecas, BigDecimal custoMaoObra,
            BigDecimal custoTotal, String observacoes, long requisicoesPendentes,
            /** Detalhamento do custo de peças: compras externas + baixado no almoxarifado (= custoPecas). */
            BigDecimal custoPecasExterno, BigDecimal custoPecasAlmoxarifado,
            /** Estimativa dos itens ainda reservados/solicitados (não entra no custo real). */
            BigDecimal custoPecasReservado,
            long requisicoesAguardandoAprovacao) {

        public static OrdemResponse of(OrdemServico o) {
            return of(o, Resumo.VAZIO);
        }

        public static OrdemResponse of(OrdemServico o, Resumo r) {
            var v = o.getVeiculo();
            return new OrdemResponse(o.getId(), o.getNumero(), o.getDataAbertura(), o.getDiasAberto(),
                    o.getSolicitante(), o.getDescricao(), v.getId(), v.getFrotaNumero(), v.getEquipamento(),
                    o.getTipo(), o.getStatus(), o.getPrioridade(), o.getDataConclusao(), o.getCustoPecas(),
                    o.getCustoMaoObra(), o.getCustoTotal(), o.getObservacoes(), r.pendentes(),
                    o.getCustoPecasExterno(), o.getCustoPecasAlmoxarifado(), r.reservado(), r.aguardandoAprovacao());
        }

        /** Situação das requisições da OS. */
        public record Resumo(long pendentes, long aguardandoAprovacao, BigDecimal reservado) {
            public static final Resumo VAZIO = new Resumo(0, 0, BigDecimal.ZERO);
        }
    }

    // ------------------------------------------------------------ Dashboard
    public record SerieFrota(String mes, double rodadoKm, double rodadoHoras, double litros, BigDecimal combustivel,
                             BigDecimal manutencao) {}

    public record Trabalhado(Long veiculoId, String frotaNumero, String equipamento, String unidade,
                             double rodado, double litros, BigDecimal combustivel, Double consumoMedio, long dias) {}

    public record Painel(
            long frotasAtivas,
            long osAbertas,
            long revisoesAVencer,
            long revisoesVencidas,
            double kmRodados,
            double horasTrabalhadas,
            BigDecimal custoCombustivel,
            BigDecimal custoManutencao,
            long emUso,
            /* card "Diários de bordo": mês de referência (yyyy-MM, sempre o anterior ao atual) e contagens desse mês */
            String diariosMesReferencia,
            long diariosEntregues,
            long diariosNaoEntregues,
            long diariosSemRegistro,
            List<SerieFrota> porMes,
            List<Trabalhado> trabalhados,
            List<ItemRanking> revisoes,
            List<ItemRanking> osPorStatus) {}
}
