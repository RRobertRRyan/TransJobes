package br.com.transjobes.epi.model.frota;

import br.com.transjobes.epi.model.Funcionario;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Diário de bordo: registra a SAÍDA (km/h inicial) e o RETORNO (km/h final) de um veículo
 * ou máquina, com o motorista/operador e o abastecimento do dia.
 * Sem medidor de retorno = veículo ainda em uso.
 */
@Entity
@Table(name = "diario_bordo")
@Getter @Setter @NoArgsConstructor
public class DiarioBordo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDate data;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "veiculo_id")
    private Veiculo veiculo;

    /** Motorista/operador cadastrado (opcional: a planilha tem só o nome). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "funcionario_id")
    private Funcionario funcionario;

    @Column(name = "motorista_nome", length = 120)
    private String motoristaNome;

    @Column(name = "medidor_saida", nullable = false)
    private Double medidorSaida;

    @Column(name = "medidor_retorno")
    private Double medidorRetorno;

    /** Local e serviço realizado ("Descrição" no diário físico). */
    @Column(length = 255)
    private String destino;

    @Column(nullable = false)
    private Double litros = 0d;

    @Column(name = "valor_combustivel", nullable = false, precision = 12, scale = 2)
    private BigDecimal valorCombustivel = BigDecimal.ZERO;

    /** DIARIO (lançamento diário) ou CONSOLIDADO (resumo mensal migrado da planilha). */
    @Column(nullable = false, length = 12)
    private String origem = "DIARIO";

    @Column(length = 255)
    private String observacoes;

    /** Quem assinou/conferiu a linha no diário físico. */
    @Column(length = 120)
    private String assinatura;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private LocalDateTime criadoEm;

    @PrePersist
    void prePersist() { criadoEm = LocalDateTime.now(); }

    @Transient
    public Double getRodado() {
        return medidorRetorno == null ? null : medidorRetorno - medidorSaida;
    }
}
