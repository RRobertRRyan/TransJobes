package br.com.transjobes.epi.model.frota;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/** Veículo (medido em km) ou máquina (medida em horas) da frota – RF.007 / UC.003. */
@Entity
@Table(name = "veiculo")
@Getter @Setter @NoArgsConstructor
public class Veiculo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "frota_numero", nullable = false, unique = true, length = 10)
    private String frotaNumero;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TipoVeiculo tipo;

    @Column(nullable = false, length = 120)
    private String equipamento;

    @Column(length = 60)
    private String marca;

    @Column(length = 60)
    private String modelo;

    @Column(name = "ano_fabricacao")
    private Integer anoFabricacao;

    @Column(unique = true, length = 10)
    private String placa;

    @Column(nullable = false)
    private Boolean ativo = true;

    /** Hodômetro (km) ou horímetro (h) atual. */
    @Column(name = "medidor_atual")
    private Double medidorAtual;

    // ------- revisão preventiva
    @Column(name = "data_ultima_revisao")
    private LocalDate dataUltimaRevisao;

    @Column(name = "medidor_ultima_revisao")
    private Double medidorUltimaRevisao;

    /** Intervalo entre revisões: 10.000 km (veículos) ou 250 h (máquinas). */
    @Column(name = "intervalo_revisao", nullable = false)
    private Integer intervaloRevisao;

    /** Validade da revisão em meses (6 na planilha). */
    @Column(name = "validade_revisao_meses", nullable = false)
    private Integer validadeRevisaoMeses = 6;

    @Column(length = 255)
    private String observacoes;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private LocalDateTime criadoEm;

    @Column(name = "atualizado_em")
    private LocalDateTime atualizadoEm;

    @PrePersist
    void prePersist() { criadoEm = LocalDateTime.now(); }

    @PreUpdate
    void preUpdate() { atualizadoEm = LocalDateTime.now(); }

    // ------- regras de revisão (iguais às da planilha "Revisão Preventiva")
    @Transient
    public Double getMedidorProximaRevisao() {
        return medidorUltimaRevisao == null ? null : medidorUltimaRevisao + intervaloRevisao;
    }

    @Transient
    public LocalDate getValidadeRevisao() {
        return dataUltimaRevisao == null ? null : dataUltimaRevisao.plusMonths(validadeRevisaoMeses);
    }

    @Transient
    public Long getDiasParaVencer() {
        var v = getValidadeRevisao();
        return v == null ? null : ChronoUnit.DAYS.between(LocalDate.now(), v);
    }

    @Transient
    public StatusRevisao getStatusRevisao() {
        if (dataUltimaRevisao == null) return StatusRevisao.SEM_REGISTRO;
        long dias = getDiasParaVencer();
        Double prox = getMedidorProximaRevisao();
        boolean passouMedidor = prox != null && medidorAtual != null && medidorAtual >= prox;
        if (dias < 0 || passouMedidor) return StatusRevisao.VENCIDO;
        boolean pertoMedidor = prox != null && medidorAtual != null && prox - medidorAtual <= intervaloRevisao * 0.1;
        if (dias <= 30 || pertoMedidor) return StatusRevisao.EM_ATENCAO;
        return StatusRevisao.EM_DIA;
    }
}
