package br.com.transjobes.epi.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Equipamento de Proteção Individual ou item de uniforme controlado em estoque (RF.001). */
@Entity
@Table(name = "epi")
@Getter @Setter @NoArgsConstructor
public class Epi {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20)
    private String codigo;

    @Column(nullable = false, unique = true, length = 120)
    private String descricao;

    @Column(nullable = false, length = 60)
    private String categoria;

    /** Certificado de Aprovação (Ministério do Trabalho). Uniformes não possuem CA. */
    @Column(length = 20)
    private String ca;

    @Column(name = "validade_ca")
    private LocalDate validadeCa;

    /** Código de barras do produto (leitor ou digitado); único entre os EPIs. */
    @Column(name = "codigo_barras", unique = true, length = 64)
    private String codigoBarras;

    /** Item do Book Rumo ({@link CatalogoEpi}) de onde vieram CA e validade; null = cadastro manual. */
    @Column(name = "catalogo_id")
    private Long catalogoId;

    @Column(name = "estoque_minimo", nullable = false)
    private Integer estoqueMinimo = 0;

    @Column(name = "estoque_maximo", nullable = false)
    private Integer estoqueMaximo = 0;

    @Column(name = "valor_unitario", nullable = false, precision = 12, scale = 2)
    private BigDecimal valorUnitario = BigDecimal.ZERO;

    /** Saldo mantido pela camada de serviço a cada movimentação. */
    @Column(name = "saldo_atual", nullable = false)
    private Integer saldoAtual = 0;

    /** Unidades comprometidas com requisições de OS aguardando retirada (ainda no estoque físico). */
    @Column(name = "saldo_reservado", nullable = false)
    private Integer saldoReservado = 0;

    @Column(length = 255)
    private String observacoes;

    /** Exclusão lógica (RF.001). */
    @Column(nullable = false)
    private Boolean ativo = true;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private LocalDateTime criadoEm;

    @Column(name = "atualizado_em")
    private LocalDateTime atualizadoEm;

    @PrePersist
    void prePersist() { criadoEm = LocalDateTime.now(); }

    @PreUpdate
    void preUpdate() { atualizadoEm = LocalDateTime.now(); }

    /** Saldo livre para novas entregas ou requisições. */
    @Transient
    public int getSaldoDisponivel() {
        return saldoAtual - saldoReservado;
    }

    @Transient
    public StatusEstoque getStatus() {
        if (saldoAtual < estoqueMinimo) return StatusEstoque.ABAIXO_MINIMO;
        if (saldoAtual > estoqueMaximo) return StatusEstoque.ACIMA_MAXIMO;
        return StatusEstoque.OK;
    }
}
