package br.com.transjobes.epi.model.frota;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Controle mensal de entrega do diário de bordo físico (grade "Entregue / Não entregue"). */
@Entity
@Table(name = "diario_entrega", uniqueConstraints = @UniqueConstraint(columnNames = {"veiculo_id", "mes"}))
@Getter @Setter @NoArgsConstructor
public class DiarioEntrega {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "veiculo_id")
    private Veiculo veiculo;

    /** Mês no formato yyyy-MM. */
    @Column(nullable = false, length = 7)
    private String mes;

    @Column(nullable = false)
    private Boolean entregue;
}
