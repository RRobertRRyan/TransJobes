package br.com.transjobes.epi.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Registro de entrada/saída de estoque com rastreabilidade completa (RF.002). */
@Entity
@Table(name = "movimentacao")
@Getter @Setter @NoArgsConstructor
public class Movimentacao {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDate data;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private TipoMovimentacao tipo;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "epi_id")
    private Epi epi;

    /** Funcionário requisitante (obrigatório em entregas, devoluções e baixas). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "funcionario_id")
    private Funcionario funcionario;

    @Column(nullable = false)
    private Integer quantidade;

    @Column(name = "valor_unitario", nullable = false, precision = 12, scale = 2)
    private BigDecimal valorUnitario;

    @Column(name = "valor_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal valorTotal;

    /** Nº da nota fiscal / pedido (entradas). */
    @Column(length = 40)
    private String documento;

    @Column(length = 120)
    private String fornecedor;

    @Column(length = 255)
    private String observacoes;

    /** Usuário do sistema que registrou a movimentação (auditoria). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "registrado_por_id")
    private Usuario registradoPor;

    /** OS de origem quando a saída veio de uma requisição de materiais. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ordem_servico_id")
    private br.com.transjobes.epi.model.frota.OrdemServico ordemServico;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requisicao_id")
    private br.com.transjobes.epi.model.requisicao.RequisicaoMaterial requisicao;

    /** Como o funcionário foi autenticado na retirada (FACIAL / CONTINGENCIA). */
    @Enumerated(EnumType.STRING)
    @Column(name = "metodo_validacao", length = 15)
    private br.com.transjobes.epi.model.requisicao.MetodoValidacao metodoValidacao;

    @Column(name = "score_biometrico", precision = 5, scale = 4)
    private BigDecimal scoreBiometrico;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private LocalDateTime criadoEm;

    @Column(name = "atualizado_em")
    private LocalDateTime atualizadoEm;

    @PrePersist
    void prePersist() { criadoEm = LocalDateTime.now(); calcularTotal(); }

    @PreUpdate
    void preUpdate() { atualizadoEm = LocalDateTime.now(); calcularTotal(); }

    public void calcularTotal() {
        if (valorUnitario != null && quantidade != null) {
            valorTotal = valorUnitario.multiply(BigDecimal.valueOf(quantidade));
        }
    }
}
