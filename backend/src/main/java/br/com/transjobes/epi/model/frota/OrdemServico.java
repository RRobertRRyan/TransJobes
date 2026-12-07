package br.com.transjobes.epi.model.frota;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/** Ordem de Serviço de manutenção (RF.008 / RF.009 / UC.004). */
@Entity
@Table(name = "ordem_servico")
@Getter @Setter @NoArgsConstructor
public class OrdemServico {

    public enum Status { PENDENTE, EM_ANDAMENTO, CONCLUIDA, CANCELADA }
    public enum Tipo { CORRETIVA, PREVENTIVA }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Integer numero;

    @Column(name = "data_abertura", nullable = false)
    private LocalDate dataAbertura;

    @Column(nullable = false, length = 120)
    private String solicitante;

    @Column(nullable = false, length = 255)
    private String descricao;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "veiculo_id")
    private Veiculo veiculo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Tipo tipo = Tipo.CORRETIVA;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private Status status = Status.PENDENTE;

    /** 1 = urgente, 2 = alta, 3 = normal. */
    private Integer prioridade;

    @Column(name = "data_conclusao")
    private LocalDate dataConclusao;

    /**
     * Custo TOTAL de peças, calculado: {@link #custoPecasExterno} + materiais baixados do almoxarifado
     * (soma das requisições RETIRADAS). Não é digitado pelo usuário.
     */
    @Column(name = "custo_pecas", nullable = false, precision = 12, scale = 2)
    private BigDecimal custoPecas = BigDecimal.ZERO;

    /** Compras externas/avulsas (peças que não passaram pelo almoxarifado). Único valor de peças digitado. */
    @Column(name = "custo_pecas_externo", nullable = false, precision = 12, scale = 2)
    private BigDecimal custoPecasExterno = BigDecimal.ZERO;

    @Column(name = "custo_mao_obra", nullable = false, precision = 12, scale = 2)
    private BigDecimal custoMaoObra = BigDecimal.ZERO;

    @Column(length = 255)
    private String observacoes;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private LocalDateTime criadoEm;

    @PrePersist
    void prePersist() { criadoEm = LocalDateTime.now(); }

    @Transient
    public long getDiasAberto() {
        LocalDate fim = dataConclusao != null ? dataConclusao : LocalDate.now();
        return Math.max(0, ChronoUnit.DAYS.between(dataAbertura, fim));
    }

    @Transient
    public BigDecimal getCustoTotal() {
        return custoPecas.add(custoMaoObra);
    }

    /** Parte do custo de peças que veio do almoxarifado (baixas por biometria/contingência). */
    @Transient
    public BigDecimal getCustoPecasAlmoxarifado() {
        return custoPecas.subtract(custoPecasExterno).max(BigDecimal.ZERO);
    }

    /** Recalcula o total a partir das compras externas e do valor já baixado do almoxarifado. */
    public void recalcularCustoPecas(BigDecimal baixadoAlmoxarifado) {
        custoPecas = custoPecasExterno.add(baixadoAlmoxarifado != null ? baixadoAlmoxarifado : BigDecimal.ZERO);
    }

    @Transient
    public boolean isAberta() {
        return status == Status.PENDENTE || status == Status.EM_ANDAMENTO;
    }
}
